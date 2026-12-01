package rego4k.evaluator

import rego4k.ast.traversals.cyclicParts
import rego4k.ast.traversals.refPathVars
import rego4k.ast.terms.*
import rego4k.errors.RegoException
import rego4k.values.*
import rego4k.ast.traversals.evaluable
import rego4k.ast.traversals.terms
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.trampolines.checkpoint

// Unification of terms with terms and with values: `=`, `:=`, function args, and patterns in refs and `some ... in`.

/**
 * Returns true if [t] can be evaluated to values now, with the vars that are bound in [env]. The compiler orders the
 * bodies with the same rule ([rego4k.ast.traversals.evaluable]). A comprehension can always be evaluated:
 * the compiler made sure that its vars are bound or local.
 */
internal fun canEval(t: Term, env: Env): Boolean = evaluable(t, env::isBound) { true }

/**
 * Unifies the terms [a] and [b], and calls [k] for each way that they become equal.
 * - If [a] and [b] are both arrays or both objects, and one of them cannot be evaluated, unify them element by element.
 *   See [unifyPairs].
 * - If not, evaluate a side that can be evaluated, and match the other side against each of its values. See [unifyValue].
 * - If a side is an unbound var, and the other side refers to it only in object keys, evaluate the other parts of that
 *   side, and do not bind the var. See [cyclicParts].
 *
 * ```rego
 * x := [1, 2]                              # The right side can be evaluated. Match x against [1, 2]: x = [1, 2].
 * [x, 2] = [1, y]                          # Neither side can be evaluated. Unify x with 1 and 2 with y.
 * {"a": x, "b": 2} = {"b": y, "a": 1}      # The keys match, so unify x with 1 and 2 with y.
 * ```
 */
internal suspend fun Evaluator.unify(a: Term, b: Term, ctx: Ctx, env: Env, k: Continuation): Boolean {
    if (a is ArrayTerm && b is ArrayTerm && !(canEval(a, env) && canEval(b, env))) {
        if (a.items.size != b.items.size) return true
        return unifyPairs(a.items.zip(b.items), ctx, env, k)
    }
    if (a is ObjectTerm && b is ObjectTerm && !(canEval(a, env) && canEval(b, env))) {
        if (a.entries.size != b.entries.size) return true
        return evalList(a.entries.map { it.first }, ctx, env) { ak ->
            evalList(b.entries.map { it.first }, ctx, env) { bk ->
                val bm = bk.zip(b.entries.map { it.second }).toMap()
                if (bm.size != ak.size || ak.any { it !in bm }) true
                else unifyPairs(ak.mapIndexed { i, key -> a.entries[i].second to bm[key]!! }, ctx, env, k)
            }
        }
    }
    if (canEval(a, env)) return evalTerm(a, ctx, env) { v -> unifyValue(b, v, ctx, env, k) }
    if (canEval(b, env)) return evalTerm(b, ctx, env) { v -> unifyValue(a, v, ctx, env, k) }
    for ((v, t) in listOf(a to b, b to a)) {
        val parts = (v as? Var)?.takeIf { !env.isBound(it.name) }?.let { cyclicParts(it.name, t) } ?: continue
        return evalList(parts, ctx, env) { k() }
    }
    throw RegoException(RegoException.UNSAFE_VAR, "cannot unify ${a} with ${b}")
}

/**
 * Unifies each pair of terms, with deferral. First the evaluator unifies a pair that has a side that can be evaluated.
 * The bindings of that pair can make other pairs evaluable. A pair that cannot be evaluated waits for them.
 * A simple pair (a constant or a var against a term that binds no var) matches in at most one way, so a loop matches it,
 * not a nested call. Thus `[x0, ..., x99999] = [0, ..., 99999]` does not use the stack in proportion to its size.
 *
 * ```rego
 * [x, y] = [y, 1]
 * # The pairs are (x, y) and (y, 1).
 * # 1. x and y are not bound, so (x, y) waits.
 * # 2. 1 can be evaluated. Unify (y, 1): y = 1.
 * # 3. Now y is bound. Unify (x, y): x = 1.
 * ```
 */
internal suspend fun Evaluator.unifyPairs(pairs: List<Pair<Term, Term>>, ctx: Ctx, env: Env, k: Continuation): Boolean {
    val mark = env.mark()
    try {
        val waiting = ArrayList<Pair<Term, Term>>()
        for ((i, pair) in pairs.withIndex()) {
            val (x, y) = pair
            val simple = when {
                isSimplePattern(x) && canEval(y, env) && evaluatesInLoop(y, env) -> y to x
                isSimplePattern(y) && canEval(x, env) && evaluatesInLoop(x, env) -> x to y
                else -> null
            }
            if (simple == null) {
                if (canEval(x, env) || canEval(y, env)) return unifyPairsInOrder(waiting + pairs.subList(i, pairs.size), ctx, env, k)
                waiting += pair
                continue
            }
            val (evaluable, pattern) = simple
            val found = ArrayList<Value>(1)
            evalTerm(evaluable, ctx, env) { found += it; true }
            when (found.size) {
                0 -> return true
                1 -> if (!matchSimple(pattern, found[0], env)) return true
                else -> return found.all { v ->
                    unifyValue(pattern, v, ctx, env) { unifyPairs(waiting + pairs.subList(i + 1, pairs.size), ctx, env, k) }
                }
            }
        }
        return if (waiting.isEmpty()) k() else unifyPairsInOrder(waiting, ctx, env, k)
    } finally {
        env.undo(mark)
    }
}

/** The order of [unifyPairs], for the pairs that are not simple: each time, the first pair that has a side that can be evaluated. */
private suspend fun Evaluator.unifyPairsInOrder(pairs: List<Pair<Term, Term>>, ctx: Ctx, env: Env, k: Continuation): Boolean {
    val idx = pairs.indexOfFirst { (x, y) -> canEval(x, env) || canEval(y, env) }.let { if (it < 0) 0 else it }
    val (x, y) = pairs[idx]
    return unify(x, y, ctx, env) { unifyPairs(pairs.filterIndexed { i, _ -> i != idx }, ctx, env, k) }
}

/**
 * If the unification of [a] and [b] can run in a loop, without a nested call, returns the side that [unify] evaluates
 * and the other side. This is so if [unify] evaluates a side that [evaluatesInLoop], and the other side is a simple
 * pattern. Then the unification has at most one solution for each value. The loop of a body uses it (see [evalBody]).
 *
 * ```rego
 * x := count(input.xs)     # (count(input.xs), x)
 * input.x = 1              # (input.x, 1)
 * x := input.xs[_]         # null: the ref binds a var
 * [x, y] := input.pair     # null: [x, y] is not a simple pattern
 * ```
 */
internal fun loopUnification(a: Term, b: Term, env: Env): Pair<Term, Term>? = when {
    canEval(a, env) -> (a to b).takeIf { isSimplePattern(b) && evaluatesInLoop(a, env) }
    canEval(b, env) -> (b to a).takeIf { isSimplePattern(a) && evaluatesInLoop(b, env) }
    else -> null
}

/** A constant, or a var that is not `input` or `data`. It matches a value in at most one way. See [matchSimple]. */
internal fun isSimplePattern(t: Term) = t is Scalar || (t is Var && t.name != "input" && t.name != "data")

/**
 * True if a loop can evaluate [t]: the evaluation of [t] binds no var (each var in a ref path of [t] is bound), and
 * does not read rules. A term that reads rules continues the evaluation at the first value of the rules, as in OPA
 * (see [readsRules]).
 */
internal fun evaluatesInLoop(t: Term, env: Env) = refPathVars(t).all { env.isBound(it) } && !readsRules(t)

/** Matches the simple pattern [t] against [v]. Binds [t] if it is an unbound var. Returns false if they do not match. */
internal fun matchSimple(t: Term, v: Value, env: Env): Boolean = when (t) {
    is Scalar -> t.value == v
    is Var -> env[t.name]?.let { it == v } ?: true.also { env.bind(t.name, v) }
    else -> error("not a simple pattern: $t")
}

/**
 * Matches the term [t] as a pattern against the value [v], and calls [k] if they match.
 * It binds the vars of [t] that are not bound, and undoes the bindings after [k] returns.
 *
 * ```rego
 * x               # If x is not bound, bind x = v. If x is bound, compare its value with v.
 * [a, 2]          # v = [1, 2]: a = 1. v = [1, 3] or v = [1]: no match.
 * {"k": a}        # v = {"k": 1}: a = 1. v = {"k": 1, "j": 2}: no match, because the keys must be the same.
 * count(xs)       # Any other term: evaluate it, and compare each value with v.
 * ```
 */
internal suspend fun Evaluator.unifyValue(t: Term, v: Value, ctx: Ctx, env: Env, k: Continuation): Boolean = when (t) {
    is Var -> {
        val cur = env[t.name]
        when {
            cur != null -> if (cur == v) k() else true
            t.name == "input" || t.name == "data" -> evalTerm(t, ctx, env) { if (it == v) k() else true }
            else -> bindThen(t.name, v, env, k)
        }
    }
    is Scalar -> if (t.value == v) k() else true
    is ArrayTerm -> if (v is Arr && v.size == t.items.size) unifyItems(t.items, v.items, 0, ctx, env, k) else true
    is ObjectTerm -> if (v is Obj && v.size == t.entries.size) {
        evalList(t.entries.map { it.first }, ctx, env) { keys ->
            if (keys.toSet().size != keys.size) true
            else {
                val vals = keys.map { v[it] }
                if (vals.any { it == null }) true
                else unifyItems(t.entries.map { it.second }, vals.map { it!! }, 0, ctx, env, k)
            }
        }
    } else true
    else -> evalTerm(t, ctx, env) { tv -> if (tv == v) k() else true }
}

/** Binds the var [name] to [v], calls [k], and undoes the binding. */
private suspend fun bindThen(name: String, v: Value, env: Env, k: Continuation): Boolean {
    val mark = env.mark()
    env.bind(name, v)
    val more = k()
    env.undo(mark)
    return more
}

/**
 * Matches each term of [terms], from index [i], against the value at the same index of [values]. Then calls [k].
 *
 * A constant, a bound var and an unbound var match a value in at most one way, so a loop matches them, not a nested
 * call. Thus a long pattern does not use the stack: `[x0, x1, ..., x99999] = a` needs one call. Each other term (a ref,
 * a call or a collection) needs a nested call, because it can match in more than one way.
 */
internal suspend fun Evaluator.unifyItems(terms: List<Term>, values: List<Value>, i: Int, ctx: Ctx, env: Env, k: Continuation): Boolean {
    checkpoint()
    val mark = env.mark()
    try {
        for (j in i until terms.size) {
            if (!isSimplePattern(terms[j])) return unifyValue(terms[j], values[j], ctx, env) { unifyItems(terms, values, j + 1, ctx, env, k) }
            if (!matchSimple(terms[j], values[j], env)) return true
        }
        return k()
    } finally {
        env.undo(mark)
    }
}
