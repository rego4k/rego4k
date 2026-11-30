package rego4k.evaluator

import rego4k.errors.RegoException
import rego4k.values.RegoText
import rego4k.ast.*
import rego4k.ast.terms.*
import rego4k.ast.exprkinds.*
import rego4k.values.*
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
 * Compares two terms in OPA's order of terms (`ast.Compare`). OPA keeps the items of a set term and the entries of an
 * object term in this order. Thus it evaluates them in this order, and if two keys of an object have the same value,
 * the object keeps the value of the last one. The order is: constants (in the order of their values), template
 * strings, vars (by name), refs, arrays, objects, sets, comprehensions and calls. Refs and arrays compare their terms.
 *
 * ```rego
 * x := "a"
 * {"a": 1, x: 2}               # {"a": 2}: "a" comes before x
 * {x: 1, "a": 2}               # {"a": 1}
 * {input.nope, data.p.c}       # data.p.c is evaluated first: data comes before input
 * ```
 */
private fun compareTerms(a: Term, b: Term): Int {
    val rank = termRank(a).compareTo(termRank(b))
    return when {
        rank != 0 -> rank
        a is Scalar && b is Scalar -> a.value.compareTo(b.value)
        a is Var && b is Var -> a.name.compareTo(b.name)
        a is Ref && b is Ref -> compareTermLists(listOf(a.head) + a.path, listOf(b.head) + b.path)
        a is ArrayTerm && b is ArrayTerm -> compareTermLists(a.items, b.items)
        else -> 0
    }
}

/** Compares two lists of terms item by item, then by their sizes. See [compareTerms]. */
private fun compareTermLists(a: List<Term>, b: List<Term>): Int {
    for (i in 0 until minOf(a.size, b.size)) compareTerms(a[i], b[i]).let { if (it != 0) return it }
    return a.size.compareTo(b.size)
}

/** The rank of the kind of [t] in OPA's order of terms (`valueSortOrder`). A constant has the rank of its value type. */
private fun termRank(t: Term): Int = when (t) {
    is Scalar -> 0
    is TemplateString -> 4
    is Var -> 5
    is Ref -> 6
    is ArrayTerm -> 7
    is ObjectTerm -> 8
    is SetTerm -> 9
    is ArrayCompr -> 10
    is ObjectCompr -> 11
    is SetCompr -> 12
    is Call -> 13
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
 * evaluate now. Thus a ref can bind a var that another term of the list uses.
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

    /**
     * Evaluates the terms that are not evaluated yet. A term that binds no var and gives one value is evaluated in a
     * loop, not in a nested call, so a long list does not use the stack: `[1, 2, ..., 100000]` needs one call.
     * A term that binds vars, or that gives more than one value (for example `walk(x)`), needs a nested call for each
     * value, so that the next terms see its bindings. A term that reads rules needs a nested call too, so that the
     * rest of the evaluation continues at the first value of the rules, as in OPA (see [readsRules]).
     * While the loop runs, the bindings do not change, so a term that cannot be evaluated stays so, and the search for
     * the next term continues from [from].
     */
    fun evalRemaining(remaining: Int): Boolean {
        val done = ArrayList<Int>()
        try {
            var left = remaining
            var from = 0
            while (left > 0) {
                var idx = (from until terms.size).firstOrNull { !evaluated[it] && canEval(terms[it], env) } ?: -1
                if (idx < 0) idx = evaluated.indexOfFirst { !it } else from = idx + 1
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
