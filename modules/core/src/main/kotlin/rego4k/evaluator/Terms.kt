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
import rego4k.trampolines.STACK_LEVELS
import rego4k.trampolines.checkpoint
import rego4k.evaluator.documents.evalRef
import rego4k.evaluator.documents.evalRootRef
import rego4k.ast.sources.Location
import rego4k.evaluator.tracers.NodeKind
import rego4k.parser.body
import rego4k.ast.traversals.walk
import rego4k.optins.Rego4kVolatile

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
@Rego4kVolatile suspend fun Evaluation.evalTerm(t: Term, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean = when (t) {
    is Scalar -> k(t.value)
    is Var -> {
        val v = env[t.name]
        if (v != null) k(v) else evalRootRef(t.location, t.name, emptyList(), ctx, env, k)
    }
    is Ref -> evalRef(t, ctx, env, k)
    is ArrayTerm -> evalList(t.items, ctx, env) { k(Arr(it)) }
    // OPA keeps the items of a set and the entries of an object in the order of their terms, and evaluates them in it.
    is SetTerm -> evalList(t.items.sortedWith(::compareTerms), ctx, env) { k(SetV(it)) }
    is ObjectTerm -> {
        val entries = t.entries.sortedWith { a, b -> compareTerms(a.first, b.first) }
        evalList(entries.flatMap { listOf(it.first, it.second) }, ctx, env) { vs -> k(Obj(entries.indices.map { vs[2 * it] to vs[2 * it + 1] })) }
    }
    is ArrayCompr -> evalCollection(t.location, t.head, t.body, ctx, env) { k(Arr(it)) }
    is SetCompr -> evalCollection(t.location, t.head, t.body, ctx, env) { k(SetV(it)) }
    is ObjectCompr -> evalObjectCompr(t, ctx, env, k)
    is Call -> {
        val arity = arityOf(t.opName) ?: t.args.size
        evalCall(t, arity, ctx, env, k)
    }
    is TemplateString -> evalTemplateString(t, ctx, env, k)
}

/**
 * Evaluates the [head] of an array or set comprehension at [location] for each solution of its [body], and calls [k] with
 * all the values.
 */
private suspend fun Evaluation.evalCollection(location: Location?, head: Term, body: Body, ctx: Ctx, env: Env, k: ValueContinuation<List<Value>>): Boolean {
    val out = ArrayList<Value>()
    evalBodyNode(NodeKind.COMPREHENSION, location, body, ctx, env) { evalTerm(head, ctx, env) { out += it; true } }
    return k(out)
}

/**
 * Evaluates a template string: its text with the text of each placeholder (see [placeholderText]). As in OPA, the
 * placeholders are the args of a call: the evaluation continues at the first value of the rules of a placeholder.
 */
private suspend fun Evaluation.evalTemplateString(t: TemplateString, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean {
    val placeholders = t.parts.filterIsInstance<Term>()
    return evalList(placeholders, ctx, env) { values ->
        val texts = placeholders.zip(values) { part, value -> placeholderText(part, value) }.iterator()
        k(Str.join(t.parts.map { if (it is String) Str(it) else texts.next() }))
    }
}

/**
 * Evaluates an object comprehension. If two solutions give the same key with different values, it is a conflict.
 *
 * ```rego
 * {k: 1 | some k in ["a", "b"]}                 # {"a": 1, "b": 1}
 * {k: v | some v in [1, 2]; k := "a"}           # conflict: "a" gets 1 and 2
 * ```
 */
private suspend fun Evaluation.evalObjectCompr(t: ObjectCompr, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean {
    val out = LinkedHashMap<Value, Value>()
    evalBodyNode(NodeKind.COMPREHENSION, t.location, t.body, ctx, env) {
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
 * The text of one placeholder of a template string, with the [value] of the placeholder term [part]. The placeholder
 * is a var, a scalar, or a set that the compiler makes of any other placeholder, as OPA does (see `placeholder` in the
 * resolution). The set of a placeholder has no value or one value. A string goes in with its bytes and without
 * quotes, and other values go in as Rego text. An empty set gives `<undefined>`.
 *
 * ```rego
 * $"n={[1, "s"]} s={"s"}"       # "n=[1, \"s\"] s=s"
 * $"a{input.nope}b"             # "a<undefined>b"
 * ```
 */
private fun placeholderText(part: Term, value: Value): Str {
    val text = if (part is SetCompr || part is SetTerm) (value as SetV).firstOrNull() else value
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
@Rego4kVolatile suspend fun Evaluation.evalList(terms: List<Term>, ctx: Ctx, env: Env, k: ValueContinuation<List<Value>>): Boolean {
    val known = ArrayList<Value>(terms.size)
    for (t in terms) known += knownValue(t, env) ?: groundValue(t) ?: return evalTerms(terms, ctx, env, k)
    return k(known)
}

/**
 * The value of [t] if it is a collection of constants, at any depth. If not, null. Its value is the value that
 * [evalTerm] gives, but one walk finds it. Thus arrays nested 10000 levels deep take linear time, not one walk of the
 * items for each level.
 */
private fun groundValue(t: Term): Value? = if (t !is ArrayTerm && t !is SetTerm && t !is ObjectTerm) null else constantValue(t, null, 0)

/** The value of [t] if it has one without an evaluation: a constant or a bound var. If not, null. */
@Rego4kVolatile fun knownValue(t: Term, env: Env): Value? = when (t) {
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
@Rego4kVolatile fun constantValue(t: Term, env: Env): Value? = constantValue(t, env, 0)

/**
 * [constantValue] of [t] at the [depth] of the recursion. Without an [env], a var has no value: then it is [groundValue].
 * See [STACK_LEVELS] for the form of the recursion.
 */
private fun constantValue(t: Term, env: Env?, depth: Int): Value? =
    constantLevel(t, env) { if (depth < STACK_LEVELS) constantValue(it, env, depth + 1) else deepConstantValue(it, env) }

private fun deepConstantValue(t: Term, env: Env?): Value? = DeepRecursiveFunction<Term, Value?> { part -> constantLevel(part, env) { callRecursive(it) } }(t)

/** One level of [constantValue]: the value of [t] from the [value]s of its parts. */
private inline fun constantLevel(t: Term, env: Env?, value: (Term) -> Value?): Value? = when (t) {
    is Scalar -> t.value
    is Var -> env?.get(t.name)
    is ArrayTerm -> Arr(t.items.map { value(it) ?: return null })
    is SetTerm -> SetV(t.items.map { value(it) ?: return null })
    is ObjectTerm -> Obj(t.entries.map { (value(it.first) ?: return null) to (value(it.second) ?: return null) })
    else -> null
}

/** The part of [evalList] for a list with a term that is not a constant or a bound var. */
private suspend fun Evaluation.evalTerms(terms: List<Term>, ctx: Ctx, env: Env, k: ValueContinuation<List<Value>>): Boolean {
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
private fun hasNestedCall(t: Term): Boolean {
    walk(t) { part ->
        when (part) {
            is Call, is TemplateString -> return true
            is Ref -> listOf(part.head) + part.path
            is ArrayTerm -> part.items
            is SetTerm -> part.items
            is ObjectTerm -> part.entries.flatMap { it.toList() }
            is Var, is Scalar, is ArrayCompr, is SetCompr, is ObjectCompr -> emptyList()
        }
    }
    return false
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
@Rego4kVolatile fun readsRules(t: Term): Boolean {
    walk(t) { part ->
        when (part) {
            is Var -> if (part.name == "data") return true else emptyList()
            is Ref -> listOf(part.head) + part.path
            is Call -> if (part.opName.startsWith("data.")) return true else part.args
            is ArrayTerm -> part.items
            is SetTerm -> part.items
            is ObjectTerm -> part.entries.flatMap { it.toList() }
            is TemplateString -> part.parts.filterIsInstance<Term>()
            is Scalar, is ArrayCompr, is SetCompr, is ObjectCompr -> emptyList()
        }
    }
    return false
}
