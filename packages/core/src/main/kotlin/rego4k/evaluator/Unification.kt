package rego4k.evaluator

import rego4k.ast.terms.*
import rego4k.errors.RegoException
import rego4k.values.*
import rego4k.ast.traversals.collectVars
import rego4k.ast.traversals.terms
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env

// Unification of terms with terms and with values: `=`, `:=`, function args, and patterns in refs and `some ... in`.

/**
 * Returns true if [t] can be evaluated to values now. Each var that [t] needs must be bound, but a var in a ref path
 * can be unbound, because the walk of the ref enumerates it. A comprehension can always be evaluated:
 * the compiler made sure that its vars are bound or local.
 *
 * ```rego
 * x               # true only if x is bound
 * input.a[i]      # true: i can be unbound
 * [x, 1]          # true only if x is bound
 * [x, input.a[x]] # true: the ref binds x before the evaluator reads x (see evalList)
 * count(x)        # true only if x is bound
 * ```
 */
internal fun Evaluator.canEval(t: Term, env: Env): Boolean = canEval(t, env, emptySet())

/** Returns true if [t] can be evaluated now, when the vars in [env] and the vars in [bound] are bound. */
private fun canEval(t: Term, env: Env, bound: Set<String>): Boolean = when (t) {
    is Scalar -> true
    is Var -> env.isBound(t.name) || t.name in bound || t.name == "input" || t.name == "data"
    is Ref -> when (val h = t.head) {
        is Var -> env.isBound(h.name) || h.name in bound || h.name == "input" || h.name == "data"
        else -> canEval(h, env, bound)
    }
    is ArrayTerm -> canEvalAll(t.items, env, bound)
    is SetTerm -> canEvalAll(t.items, env, bound)
    is ObjectTerm -> canEvalAll(t.entries.flatMap { listOf(it.first, it.second) }, env, bound)
    is Call -> canEvalAll(t.args, env, bound)
    is ArrayCompr, is SetCompr, is ObjectCompr, is TemplateString -> true
}

/**
 * Returns true if [evalList] can evaluate all [items]. It takes the items in the same order as [evalList]:
 * each item that it can evaluate binds the vars in its ref paths, and these vars count as bound for the other items.
 */
private fun canEvalAll(items: List<Term>, env: Env, bound: Set<String>): Boolean {
    var b = bound
    var waiting = items
    while (waiting.isNotEmpty()) {
        val (ready, rest) = waiting.partition { canEval(it, env, b) }
        if (ready.isEmpty()) return false
        b = b + ready.flatMap { refPathVars(it) }
        waiting = rest
    }
    return true
}

/** The vars in the ref paths of [t]. The evaluation of [t] binds them, because the walk of a ref enumerates them. */
private fun refPathVars(t: Term): Set<String> = when (t) {
    is Ref -> refPathVars(t.head) + t.path.flatMap { p ->
        when (p) {
            is Var -> setOf(p.name)
            is ArrayTerm, is ObjectTerm -> mutableSetOf<String>().also { collectVars(p, it, includeClosures = false) }
            else -> refPathVars(p)
        }
    }
    is ArrayTerm -> t.items.flatMap { refPathVars(it) }.toSet()
    is SetTerm -> t.items.flatMap { refPathVars(it) }.toSet()
    is ObjectTerm -> t.entries.flatMap { refPathVars(it.first) + refPathVars(it.second) }.toSet()
    is Call -> t.args.flatMap { refPathVars(it) }.toSet()
    else -> emptySet()
}

/**
 * Unifies the terms [a] and [b], and calls [k] for each way that they become equal.
 * - If [a] and [b] are both arrays or both objects, and one of them cannot be evaluated, unify them element by element.
 *   See [unifyPairs].
 * - If not, evaluate a side that can be evaluated, and match the other side against each of its values. See [unifyValue].
 *
 * ```rego
 * x := [1, 2]                              # The right side can be evaluated. Match x against [1, 2]: x = [1, 2].
 * [x, 2] = [1, y]                          # Neither side can be evaluated. Unify x with 1 and 2 with y.
 * {"a": x, "b": 2} = {"b": y, "a": 1}      # The keys match, so unify x with 1 and 2 with y.
 * ```
 */
internal fun Evaluator.unify(a: Term, b: Term, ctx: Ctx, env: Env, k: Continuation): Boolean {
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
    throw RegoException(RegoException.UNSAFE_VAR, "cannot unify ${a} with ${b}")
}

/**
 * Unifies each pair of terms, with deferral. First the evaluator unifies a pair that has a side that can be evaluated.
 * The bindings of that pair can make other pairs evaluable. A pair that cannot be evaluated waits for them.
 *
 * ```rego
 * [x, y] = [y, 1]
 * # The pairs are (x, y) and (y, 1).
 * # 1. x and y are not bound, so (x, y) waits.
 * # 2. 1 can be evaluated. Unify (y, 1): y = 1.
 * # 3. Now y is bound. Unify (x, y): x = 1.
 * ```
 */
internal fun Evaluator.unifyPairs(pairs: List<Pair<Term, Term>>, ctx: Ctx, env: Env, k: Continuation): Boolean {
    if (pairs.isEmpty()) return k()
    val idx = pairs.indexOfFirst { (x, y) -> canEval(x, env) || canEval(y, env) }.let { if (it < 0) 0 else it }
    val (x, y) = pairs[idx]
    val rest = pairs.filterIndexed { i, _ -> i != idx }
    return unify(x, y, ctx, env) { unifyPairs(rest, ctx, env, k) }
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
internal fun Evaluator.unifyValue(t: Term, v: Value, ctx: Ctx, env: Env, k: Continuation): Boolean = when (t) {
    is Var -> {
        val cur = env[t.name]
        when {
            cur != null -> if (cur == v) k() else true
            t.name == "input" || t.name == "data" -> evalTerm(t, ctx, env) { if (it == v) k() else true }
            else -> {
                val m = env.mark()
                env.bind(t.name, v)
                val r = k()
                env.undo(m)
                r
            }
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

/** Matches each term of [terms], from index [i], against the value at the same index of [values]. Then calls [k]. */
internal fun Evaluator.unifyItems(terms: List<Term>, values: List<Value>, i: Int, ctx: Ctx, env: Env, k: Continuation): Boolean {
    if (i == terms.size) return k()
    return unifyValue(terms[i], values[i], ctx, env) { unifyItems(terms, values, i + 1, ctx, env, k) }
}
