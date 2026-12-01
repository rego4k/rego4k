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
import rego4k.evaluator.trampolines.checkpoint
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
internal suspend fun Evaluator.evalTerm(t: Term, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean = when (t) {
    is Scalar -> k(t.value)
    is Var -> {
        val v = env[t.name]
        if (v != null) k(v) else evalRoot(t.name, ctx, k)
    }
    is Ref -> evalRef(t, ctx, env, k)
    is ArrayTerm -> evalList(t.items, ctx, env) { k(Arr(it)) }
    // OPA keeps the items of a set and the entries of an object in the order of their terms, and evaluates them in it.
    is SetTerm -> evalList(t.items.sortedWith(::compareTerms), ctx, env) { k(SetV(it)) }
    is ObjectTerm -> {
        val entries = t.entries.sortedWith { a, b -> compareTerms(a.first, b.first) }
        evalList(entries.flatMap { listOf(it.first, it.second) }, ctx, env) { vs -> k(Obj(entries.indices.map { vs[2 * it] to vs[2 * it + 1] })) }
    }
    is ArrayCompr -> evalCollection(t.head, t.body, ctx, env) { k(Arr(it)) }
    is SetCompr -> evalCollection(t.head, t.body, ctx, env) { k(SetV(it)) }
    is ObjectCompr -> evalObjectCompr(t, ctx, env, k)
    is Call -> {
        val arity = arityOf(t.opName) ?: t.args.size
        evalCall(t, arity, ctx, env, k)
    }
    is TemplateString -> evalTemplateString(t, ctx, env, k)
}

/**
 * Evaluates the unbound var [name]: `input` or `data`, the root of a document. Any other unbound var is a bug of the
 * compiler, because it orders each body so that a var is bound before a term reads it.
 */
private suspend fun Evaluator.evalRoot(name: String, ctx: Ctx, k: ValueContinuation<Value>): Boolean {
    val root = when (name) {
        "input" -> if (readLazy("input", emptyList(), ctx)) ctx.input else null
        "data" -> if (readLazy("data", emptyList(), ctx)) docValue(emptyList(), ctx) else null
        else -> throw RegoException(RegoException.INTERNAL, "var $name is unbound")
    }
    return root == null || k(root)
}

/** Evaluates the [head] of an array or set comprehension for each solution of its [body], and calls [k] with all the values. */
private suspend fun Evaluator.evalCollection(head: Term, body: Body, ctx: Ctx, env: Env, k: ValueContinuation<List<Value>>): Boolean {
    val out = ArrayList<Value>()
    evalBody(body, 0, ctx, env) { evalTerm(head, ctx, env) { out += it; true } }
    return k(out)
}

/** Evaluates a template string: its text with the text of each placeholder (see [placeholderText]). */
private suspend fun Evaluator.evalTemplateString(t: TemplateString, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean {
    val parts = ArrayList<Str>(t.parts.size)
    for (part in t.parts) parts += if (part is String) Str(part) else placeholderText(part as Term, ctx, env)
    return k(Str.join(parts))
}

/**
 * Evaluates an object comprehension. If two solutions give the same key with different values, it is a conflict.
 *
 * ```rego
 * {k: 1 | some k in ["a", "b"]}                 # {"a": 1, "b": 1}
 * {k: v | some v in [1, 2]; k := "a"}           # conflict: "a" gets 1 and 2
 * ```
 */
private suspend fun Evaluator.evalObjectCompr(t: ObjectCompr, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean {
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
 * The text of one placeholder of a template string. The placeholder is a var, a scalar, or the set comprehension that the
 * compiler makes of any other placeholder, as OPA does (see `placeholder` in the resolution). The set of a placeholder
 * has no value or one value. A string goes in with its bytes and without quotes, and other values go in as Rego text.
 * An undefined placeholder gives `<undefined>`.
 *
 * ```rego
 * $"n={[1, "s"]} s={"s"}"       # "n=[1, \"s\"] s=s"
 * $"a{input.nope}b"             # "a<undefined>b"
 * ```
 */
private suspend fun Evaluator.placeholderText(part: Term, ctx: Ctx, env: Env): Str {
    var value: Value? = null
    evalTerm(part, ctx, env) { value = it; false }
    val text = if (part is SetCompr) (value as SetV).firstOrNull() else value
    return when (text) {
        null -> Str("<undefined>")
        is Str -> text
        else -> Str(RegoText.format(text))
    }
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
internal suspend fun Evaluator.evalList(terms: List<Term>, ctx: Ctx, env: Env, k: ValueContinuation<List<Value>>): Boolean {
    val known = ArrayList<Value>(terms.size)
    for (t in terms) known += knownValue(t, env) ?: return evalTerms(terms, ctx, env, k)
    return k(known)
}

/** The value of [t] if it has one without an evaluation: a constant or a bound var. If not, null. */
internal fun knownValue(t: Term, env: Env): Value? = when (t) {
    is Scalar -> t.value
    is Var -> env[t.name]
    else -> null
}

/**
 * The value of [t] if it has one without an evaluation: a constant, a bound var, or a collection of these. If not, null.
 *
 * ```rego
 * [1, {"a": x}]     # [1, {"a": 2}] if x is 2
 * [1, input.a]      # null: a ref needs an evaluation
 * ```
 */
internal fun constantValue(t: Term, env: Env): Value? = when (t) {
    is Scalar, is Var -> knownValue(t, env)
    is ArrayTerm -> Arr(t.items.map { constantValue(it, env) ?: return null })
    is SetTerm -> SetV(t.items.map { constantValue(it, env) ?: return null })
    is ObjectTerm -> Obj(t.entries.map { (constantValue(it.first, env) ?: return null) to (constantValue(it.second, env) ?: return null) })
    else -> null
}

/** The part of [evalList] for a list with a term that is not a constant or a bound var. */
private suspend fun Evaluator.evalTerms(terms: List<Term>, ctx: Ctx, env: Env, k: ValueContinuation<List<Value>>): Boolean {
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
    suspend fun evalRemaining(remaining: Int): Boolean {
        checkpoint()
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
