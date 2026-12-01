package rego4k.evaluator

import rego4k.errors.RegoException
import rego4k.values.RegoText
import rego4k.ast.*
import rego4k.ast.terms.*
import rego4k.ast.exprkinds.*
import rego4k.values.*
import rego4k.ast.traversals.compareTerms
import rego4k.ast.traversals.refPathVars
import rego4k.ast.traversals.terms
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.documents.docValue
import rego4k.evaluator.documents.evalRef
import rego4k.evaluator.documents.readLazy
import rego4k.parser.body

// Terms: variables, collections, comprehensions, template strings and lists of terms.

/**
 * Evaluates the term [t] and calls [k] one time for each value. An undefined term does not call [k].
 *
 * ```rego
 * input.users[_].name          # one value for each user with a name: see evalRef
 * [x, y]                       # one array for each combination of the values of x and y
 * [v | some v in [2, 1, 2]]    # one value, [2, 1, 2]: a comprehension collects all the solutions of its body
 * {v | some v in [2, 1, 2]}    # one value, {1, 2}
 * {v | some v in []}           # one value, {}: a comprehension is never undefined
 * count([1, 2])                # one value, 2: see evalCall
 * ```
 *
 * The body of a comprehension uses the [Env] of the term. Thus it sees the vars of the body around it.
 */
internal fun Evaluator.evalTerm(t: Term, ctx: Ctx, env: Env, k: ValueContinuation): Boolean = when (t) {
    is Scalar -> k(t.value)
    is Var -> {
        val v = env[t.name]
        when {
            v != null -> k(v)
            t.name == "input" -> !readLazy("input", emptyList(), ctx) || ctx.input?.let(k) ?: true
            t.name == "data" -> !readLazy("data", emptyList(), ctx) || docValue(emptyList(), ctx)?.let(k) ?: true
            else -> throw RegoException(RegoException.INTERNAL, "var ${t.name} is unbound")
        }
    }
    is Ref -> evalRef(t, ctx, env, k)
    is ArrayTerm -> evalList(t.items, ctx, env) { k(Arr(it)) }
    // OPA keeps the items of a set and the entries of an object in the order of their terms, and evaluates them in it.
    is SetTerm -> evalList(t.items.sortedWith(::compareTerms), ctx, env) { k(SetV(it)) }
    is ObjectTerm -> {
        val entries = t.entries.sortedWith { a, b -> compareTerms(a.first, b.first) }
        evalList(entries.flatMap { listOf(it.first, it.second) }, ctx, env) { vs -> k(Obj(entries.indices.map { vs[2 * it] to vs[2 * it + 1] })) }
    }
    is ArrayCompr -> {
        val out = ArrayList<Value>()
        evalBody(t.body, 0, ctx, env) { evalTerm(t.head, ctx, env) { out += it; true } }
        k(Arr(out))
    }
    is SetCompr -> {
        val out = ArrayList<Value>()
        evalBody(t.body, 0, ctx, env) { evalTerm(t.head, ctx, env) { out += it; true } }
        k(SetV(out))
    }
    is ObjectCompr -> evalObjectCompr(t, ctx, env, k)
    is Call -> {
        val arity = arityOf(t.opName) ?: t.args.size
        evalCall(t, arity, ctx, env, k)
    }
    is TemplateString -> k(Str(t.parts.joinToString("") { part -> if (part is String) part else placeholderText(part, ctx, env) }))
}

/**
 * Evaluates an object comprehension. If two solutions give the same key with different values, it is a conflict.
 *
 * ```rego
 * {k: 1 | some k in ["a", "b"]}                 # {"a": 1, "b": 1}
 * {k: v | some v in [1, 2]; k := "a"}           # conflict: "a" gets 1 and 2
 * ```
 */
private fun Evaluator.evalObjectCompr(t: ObjectCompr, ctx: Ctx, env: Env, k: ValueContinuation): Boolean {
    val out = LinkedHashMap<Value, Value>()
    evalBody(t.body, 0, ctx, env) {
        evalTerm(t.key, ctx, env) { key ->
            evalTerm(t.value, ctx, env) { value ->
                val prev = out.put(key, value)
                if (prev != null && prev != value) throw RegoException.conflict(null, "object keys must be unique")
                true
            }
        }
    }
    return k(Obj(out.toList()))
}

/**
 * The text of one placeholder of a template string: a [Term], or an [Expr] with `with` modifiers.
 * The evaluator uses the first value of the placeholder. A string goes in without quotes, and other values go in
 * as Rego text. An undefined placeholder gives `<undefined>`.
 *
 * ```rego
 * $"a{[1, 2][_]}b"              # "a1b"
 * $"n={[1, "s"]} s={"s"}"       # "n=[1, \"s\"] s=s"
 * $"a{input.nope}b"             # "a<undefined>b"
 * ```
 */
private fun Evaluator.placeholderText(part: Any, ctx: Ctx, env: Env): String {
    val values = ArrayList<Value>()
    if (part is Expr) {
        val term = (part.kind as TermExpr).term
        applyWiths(part.with, 0, ctx, ctx, env) { c -> evalTerm(term, c, env) { values += it; true } }
    } else evalTerm(part as Term, ctx, env) { values += it; true }
    val first = values.firstOrNull() ?: return "<undefined>"
    return if (first is Str) first.value else RegoText.format(first)
}

/**
 * Evaluates [terms] and calls [k] with one list of values for each combination.
 * The order of evaluation is not always left to right. First the evaluator takes a term that [canEval] says it can
 * evaluate now. Thus a ref can bind a var that another term of the list uses. Of these terms, a term with a call
 * comes first: OPA moves each nested call into an expression before the expression that holds it (`expandExpr`).
 *
 * ```rego
 * data.p.r in time.date(x)
 * # OPA evaluates time.date(x) first. If it fails, OPA does not evaluate the rules of data.p.r.
 * ```
 *
 * ```rego
 * a := [0, 5]
 * x == a[x]
 * # The args of `==` are [x, a[x]]. x is not bound, but the ref a[x] can be evaluated.
 * # 1. Evaluate a[x]. It binds x = 0 and gives 0, then x = 1 and gives 5.
 * # 2. Evaluate x with each binding. The lists are [0, 0] and [1, 5]. Only [0, 0] is equal.
 * ```
 */
internal fun Evaluator.evalList(terms: List<Term>, ctx: Ctx, env: Env, k: (List<Value>) -> Boolean): Boolean {
    val values = arrayOfNulls<Value>(terms.size)
    val evaluated = BooleanArray(terms.size)
    val hasCall = BooleanArray(terms.size) { hasNestedCall(terms[it]) }

    /**
     * Evaluates the terms that are not evaluated yet. A term that binds no var and gives one value is evaluated in a
     * loop, not in a nested call, so a long list does not use the stack: `[1, 2, ..., 100000]` needs one call.
     * A term that binds vars, or that gives more than one value (for example `walk(x)`), needs a nested call for each
     * value, so that the next terms see its bindings. A term that reads rules needs a nested call too, so that the
     * rest of the evaluation continues at the first value of the rules, as in OPA (see [readsRules]).
     * While the loop runs, the bindings do not change, so a term that cannot be evaluated stays so. Thus the search for
     * the next call continues from `callsFrom`, and the search for the next other term from `from`. When no call is
     * left, the search for calls ends. Thus the loop visits each term a constant number of times.
     */
    fun evalRemaining(remaining: Int): Boolean {
        val done = ArrayList<Int>()
        try {
            var left = remaining
            var from = 0
            var callsFrom = 0
            while (left > 0) {
                val call = (callsFrom until terms.size).firstOrNull { hasCall[it] && !evaluated[it] && canEval(terms[it], env) }
                callsFrom = if (call != null) call + 1 else terms.size
                var idx = call ?: (from until terms.size).firstOrNull { !evaluated[it] && canEval(terms[it], env) }?.also { from = it + 1 } ?: -1
                if (idx < 0) idx = evaluated.indexOfFirst { !it }
                evaluated[idx] = true
                done += idx
                if (refPathVars(terms[idx]).any { !env.isBound(it) } || readsRules(terms[idx])) {
                    return evalTerm(terms[idx], ctx, env) { values[idx] = it; evalRemaining(left - 1) }
                }
                val found = ArrayList<Value>(1)
                evalTerm(terms[idx], ctx, env) { found += it; true }
                when (found.size) {
                    0 -> return true
                    1 -> values[idx] = found[0]
                    else -> return found.all { values[idx] = it; evalRemaining(left - 1) }
                }
                left--
            }
            return k(values.map { it!! })
        } finally {
            done.forEach { evaluated[it] = false }
        }
    }
    return evalRemaining(terms.size)
}

/** Returns true if [t] has a call or a template string outside a comprehension. OPA makes a template string a call. */
private fun hasNestedCall(t: Term): Boolean = when (t) {
    is Call, is TemplateString -> true
    is Ref -> hasNestedCall(t.head) || t.path.any(::hasNestedCall)
    is ArrayTerm -> t.items.any(::hasNestedCall)
    is SetTerm -> t.items.any(::hasNestedCall)
    is ObjectTerm -> t.entries.any { hasNestedCall(it.first) || hasNestedCall(it.second) }
    is Var, is Scalar, is ArrayCompr, is SetCompr, is ObjectCompr -> false
}

/**
 * Returns true if the evaluation of [t] can evaluate rules: [t] has a ref into `data` or a call of a user function,
 * outside a comprehension. OPA continues the evaluation at the first value of complete rules and functions, before it
 * evaluates their other solutions. Thus the errors of the continuation come before a conflict of the rules.
 *
 * ```rego
 * [data.example.r, 1]       # true
 * count(input.xs)           # false
 * [x | x := data.p.r]       # false: OPA evaluates a comprehension in full before it continues
 * ```
 */
internal fun readsRules(t: Term): Boolean = when (t) {
    is Var -> t.name == "data"
    is Ref -> readsRules(t.head) || t.path.any(::readsRules)
    is Call -> t.opName.startsWith("data.") || t.args.any(::readsRules)
    is ArrayTerm -> t.items.any(::readsRules)
    is SetTerm -> t.items.any(::readsRules)
    is ObjectTerm -> t.entries.any { readsRules(it.first) || readsRules(it.second) }
    is TemplateString -> t.parts.any { it is Term && readsRules(it) }
    is Scalar, is ArrayCompr, is SetCompr, is ObjectCompr -> false
}
