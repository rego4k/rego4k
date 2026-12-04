package rego4k.evaluator

import rego4k.ast.traversals.cyclicParts
import rego4k.ast.terms.*
import rego4k.errors.RegoException
import rego4k.values.*
import rego4k.ast.traversals.terms
import rego4k.ast.traversals.compareTerms
import rego4k.trampolines.checkpoint
import java.util.IdentityHashMap
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.analysis.canEval
import rego4k.evaluator.analysis.evaluatesInLoop
import rego4k.evaluator.documents.isPattern
import rego4k.ast.RuleKind
import rego4k.optins.Rego4kVolatile

// Unification of terms with terms and with values: `=`, `:=`, function args, and patterns in refs and `some ... in`.

/**
 * Unifies the operands [a] and [b] of `=` or `:=`, and calls [k] for each way that they become equal.
 *
 * OPA moves each ref and each comprehension in an array, set or object operand into an expression of its own before
 * the unification (`rewriteDynamics`, see [rego4k.compiler.checks.safevars.DynamicTerms]). Thus OPA evaluates them
 * even when the unification fails before it gets to them, and their errors occur. The evaluator evaluates these terms
 * first, in the order of OPA, and then unifies the operands with their values in place of the terms. See [unify].
 *
 * ```rego
 * 1 = [data.p.r]   # Evaluate data.p.r first. If data.p.r has a conflict, the error occurs.
 * ```
 */
@Rego4kVolatile suspend fun Evaluation.unifyOperands(a: Term, b: Term, ctx: Ctx, env: Env, k: Continuation): Boolean {
    val dynamic = ArrayList<Term>()
    dynamicTerms(a, dynamic)
    dynamicTerms(b, dynamic)
    if (dynamic.isEmpty()) return unify(a, b, ctx, env, k)
    val values = IdentityHashMap<Term, Value>()
    return evalDynamicTerms(dynamic, 0, values, ctx, env) { unify(replaced(a, values), replaced(b, values), ctx, env, k) }
}

/**
 * Adds to [found] each ref, comprehension, `input` and `data` in the array, set or object [t], in the order of OPA
 * (`rewriteDynamicsOne`): the items of a set and the entries of an object in the order of their terms.
 */
private suspend fun dynamicTerms(t: Term, found: MutableList<Term>) {
    checkpoint()
    when (t) {
        is ArrayTerm -> for (item in t.items) dynamicTerm(item, found)
        is SetTerm -> for (item in t.items.sortedWith(::compareTerms)) dynamicTerm(item, found)
        is ObjectTerm -> for ((key, value) in t.entries.sortedWith { x, y -> compareTerms(x.first, y.first) }) {
            dynamicTerm(key, found)
            dynamicTerm(value, found)
        }
        else -> {}
    }
}

/** Adds the item [t] of a composite to [found] if OPA moves it, or the terms in it that OPA moves. See [dynamicTerms]. */
private suspend fun dynamicTerm(t: Term, found: MutableList<Term>) {
    when (t) {
        is Ref, is ArrayCompr, is SetCompr, is ObjectCompr -> found += t
        is Var -> if (t.name == "input" || t.name == "data") found += t
        else -> dynamicTerms(t, found)
    }
}

/**
 * Evaluates each term of [dynamic] from index [i], with the values of the earlier terms in [values], and calls [k]
 * for each combination of values. A term that cannot be evaluated yet stays in its place.
 */
private suspend fun Evaluation.evalDynamicTerms(
    dynamic: List<Term>, i: Int, values: IdentityHashMap<Term, Value>, ctx: Ctx, env: Env, k: Continuation,
): Boolean {
    if (i == dynamic.size) return k()
    val t = dynamic[i]
    if (!canEval(t, env)) return evalDynamicTerms(dynamic, i + 1, values, ctx, env, k)
    return evalTerm(t, ctx, env) { v ->
        values[t] = v
        evalDynamicTerms(dynamic, i + 1, values, ctx, env, k).also { values.remove(t) }
    }
}

/** [t] with each term in [values] replaced by its value. */
private suspend fun replaced(t: Term, values: IdentityHashMap<Term, Value>): Term {
    checkpoint()
    values[t]?.let { return Scalar(it, t.location) }
    return when (t) {
        is ArrayTerm -> ArrayTerm(t.items.map { replaced(it, values) }, t.location)
        is SetTerm -> SetTerm(t.items.map { replaced(it, values) }, t.location)
        is ObjectTerm -> ObjectTerm(t.entries.map { (key, value) -> replaced(key, values) to replaced(value, values) }, t.location)
        else -> t
    }
}

/**
 * Unifies the terms [a] and [b], and calls [k] for each way that they become equal.
 * - If [a] and [b] are both arrays or both objects, and one of them cannot be evaluated, unify them element by element.
 *   See [unifyPairs].
 * - If not, evaluate a side that can be evaluated, and match the other side against each of its values. See [unifyValue].
 *   As in OPA, a ref goes before a comprehension, so that a comprehension that cannot match the value of the ref is not
 *   evaluated (see [canMatch]).
 * - If a side is an unbound var, and the other side refers to it only in object keys, evaluate the other parts of that
 *   side, and do not bind the var. See [cyclicParts].
 *
 * ```rego
 * x := [1, 2]                              # The right side can be evaluated. Match x against [1, 2]: x = [1, 2].
 * [x, 2] = [1, y]                          # Neither side can be evaluated. Unify x with 1 and 2 with y.
 * {"a": x, "b": 2} = {"b": y, "a": 1}      # The keys match, so unify x with 1 and 2 with y.
 * {1 | data.p.r} = input.o                 # Evaluate input.o first. If it is an object, do not evaluate the comprehension.
 * ```
 */
@Rego4kVolatile suspend fun Evaluation.unify(a: Term, b: Term, ctx: Ctx, env: Env, k: Continuation): Boolean {
    if (isComprehension(a) && isDocumentRef(b) && canEval(b, env)) return evalTerm(b, ctx, env) { v -> unifyValue(a, v, ctx, env, k) }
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
    for ((ref, other) in listOf(a to b, b to a)) if (ref is Ref && ref.path.isNotEmpty()) unifySetItem(ref, other, ctx, env, k)?.let { return it }
    if (canEval(a, env)) return evalTerm(a, ctx, env) { v -> unifyValue(b, v, ctx, env, k) }
    if (canEval(b, env)) return evalTerm(b, ctx, env) { v -> unifyValue(a, v, ctx, env, k) }
    for ((v, t) in listOf(a to b, b to a)) {
        val parts = (v as? Var)?.takeIf { !env.isBound(it.name) }?.let { cyclicParts(it.name, t) } ?: continue
        return evalList(parts, ctx, env) { k() }
    }
    throw RegoException(RegoException.UNSAFE_VAR, "cannot unify ${a.text()} with ${b.text()}: no side can be evaluated")
}

/**
 * Unifies [ref], whose last term is a pattern, with [other], as OPA does (`evalTerm.enumerate`). If [other] is not a
 * ref, OPA has its value before the ref. If the ref selects a set, OPA looks up that value in the set, and does not
 * try each item. Thus the pattern gets the value of [other], not the item of the set. The two can be equal numbers with
 * different text. Returns null if [ref] is not such a ref (see [setOf]), or if [other] is a ref.
 *
 * ```rego
 * s contains 1.0
 * s[e] = 1     # e = 1, not 1.0
 * ```
 */
private suspend fun Evaluation.unifySetItem(ref: Ref, other: Term, ctx: Ctx, env: Env, k: Continuation): Boolean? {
    if (isDocumentRef(other) || !canEval(other, env)) return null
    val last = ref.path.last().takeIf { isPattern(it, env) } ?: return null
    val set = setOf(ref, ctx, env) ?: return null
    return evalTerm(other, ctx, env) { want ->
        evalTerm(set, ctx, env) { s -> if (s is SetV && want in s) unifyValue(last, want, ctx, env, k) else true }
    }
}

/**
 * The term of the set that [ref] selects with its last term, or null if the evaluator cannot know before it evaluates the
 * ref that it is a set. It knows a local var bound to a set, as in `x[e]`, and the partial set rules at a constant path
 * of `data` without `with` values of `data`, as in `data.p.s[e]`.
 */
private fun Evaluation.setOf(ref: Ref, ctx: Ctx, env: Env): Term? {
    val head = ref.head as? Var ?: return null
    if (ref.path.size == 1 && env[head.name] is SetV) return head
    if (head.name != "data" || env.isBound("data") || ctx.dataOverrides.isNotEmpty() || ctx.lazyOverrides.isNotEmpty()) return null
    val path = ref.path.dropLast(1).map { ((it as? Scalar)?.value as? Str)?.value ?: return null }
    val rules = root.find(path)?.rules.orEmpty()
    return if (rules.isNotEmpty() && rules.all { it.kind == RuleKind.MULTI && it.suffix.isEmpty() }) Ref(head, ref.path.dropLast(1), ref.location) else null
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
@Rego4kVolatile suspend fun Evaluation.unifyPairs(pairs: List<Pair<Term, Term>>, ctx: Ctx, env: Env, k: Continuation): Boolean {
    // Patterns nested 10000 levels deep, with vars on both sides, unify through this function at each level.
    step()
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
private suspend fun Evaluation.unifyPairsInOrder(pairs: List<Pair<Term, Term>>, ctx: Ctx, env: Env, k: Continuation): Boolean {
    val idx = pairs.indexOfFirst { (x, y) -> canEval(x, env) || canEval(y, env) }.let { if (it < 0) 0 else it }
    val (x, y) = pairs[idx]
    return unify(x, y, ctx, env) { unifyPairs(pairs.filterIndexed { i, _ -> i != idx }, ctx, env, k) }
}

/** A constant, or a var that is not `input` or `data`. It matches a value in at most one way. See [matchSimple]. */
@Rego4kVolatile fun isSimplePattern(t: Term) = t is Scalar || (t is Var && t.name != "input" && t.name != "data")

/** Matches the simple pattern [t] against [v]. Binds [t] if it is an unbound var. Returns false if they do not match. */
@Rego4kVolatile fun matchSimple(t: Term, v: Value, env: Env): Boolean = when (t) {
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
 * {k: 1}, {k}     # k is not bound: no match. As in OPA, a key or a set item does not bind a var. Only a function
 *                 # parameter can have such a var.
 * count(xs)       # Any other term: evaluate it, and compare each value with v.
 * ```
 */
@Rego4kVolatile suspend fun Evaluation.unifyValue(t: Term, v: Value, ctx: Ctx, env: Env, k: Continuation): Boolean = when (t) {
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
    is ObjectTerm -> if (v is Obj && v.size == t.entries.size && t.entries.all { canEval(it.first, env) }) {
        evalList(t.entries.map { it.first }, ctx, env) { keys ->
            if (keys.toSet().size != keys.size) true
            else {
                val vals = keys.map { v[it] }
                if (vals.any { it == null }) true
                else unifyItems(t.entries.map { it.second }, vals.map { it!! }, 0, ctx, env, k)
            }
        }
    } else true
    is SetTerm -> if (canEval(t, env)) evalTerm(t, ctx, env) { tv -> if (tv == v) k() else true } else true
    is ArrayCompr, is SetCompr, is ObjectCompr -> if (canMatch(t, v)) evalTerm(t, ctx, env) { tv -> if (tv == v) k() else true } else true
    else -> evalTerm(t, ctx, env) { tv -> if (tv == v) k() else true }
}

/** True for an array, set or object comprehension. */
private fun isComprehension(t: Term) = t is ArrayCompr || t is SetCompr || t is ObjectCompr

/** True for a ref, `input` or `data`: a term that OPA evaluates before a comprehension in a unification (`biunifyValues`). */
private fun isDocumentRef(t: Term) = t is Ref || (t is Var && (t.name == "input" || t.name == "data"))

/**
 * True if OPA evaluates the comprehension [t] to match it against [v] (`biunify`). A set can match each comprehension,
 * but an array, an object or a scalar can match only a comprehension of its own kind. OPA does not evaluate a
 * comprehension that cannot match, so the errors of its body do not occur.
 */
private fun canMatch(t: Term, v: Value) = v is SetV || (v is Arr && t is ArrayCompr) || (v is Obj && t is ObjectCompr)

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
@Rego4kVolatile suspend fun Evaluation.unifyItems(terms: List<Term>, values: List<Value>, i: Int, ctx: Ctx, env: Env, k: Continuation): Boolean {
    step()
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
