package rego4k.evaluator.documents

import rego4k.ast.terms.*
import rego4k.values.Num
import rego4k.values.Value
import rego4k.evaluator.Evaluator
import rego4k.evaluator.evalTerm
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.LazyOverride

// The lazy `with` overrides of `input` and `data`: OPA evaluates them only when a ref reads their targets.

/**
 * Prepares a read of [root] (`input` or `data`) along the [keys] of a ref, in [ctx]. A key is null if it is not known
 * before the read, for example an unbound var. For each lazy override of [root] (see [LazyOverride]):
 * - If the read does not meet the target of the override, nothing happens.
 * - If the read goes below a ref or a comprehension of the value, or to a key that the value does not have, the read
 *   is undefined. OPA does not evaluate the value there: it finds no key in the term.
 * - If not, the evaluator evaluates the value, and puts it into the documents of [ctx]. If the value is undefined,
 *   a read at the target or below it is undefined.
 *
 * Returns false if the read is undefined.
 *
 * ```rego
 * [x | x := input with input as data.d]         # [data.d]
 * [x | x := input.a with input as data.d]       # []: the read goes below the ref data.d
 * [x | x := input.a with input as {"a": data.d}] # [data.d]
 * ```
 */
internal suspend fun Evaluator.readLazy(root: String, keys: List<Value?>, ctx: Ctx): Boolean {
    for (lazy in ctx.lazyOverrides.filter { it.root == root }) {
        val reach = reach(lazy, keys) ?: continue
        if (reach == Reach.UNDEFINED) return false
        val value = evaluate(lazy, ctx)
        if (value != null) ctx.resolve(lazy, value) else if (reach == Reach.AT_OR_BELOW) return false
    }
    return true
}

/** Where a read meets the target of a lazy override. */
private enum class Reach {
    /** The read is above the target: it reads the target as a part of its value. */
    ABOVE,

    /** The read is at the target, or below it in an array or object of the value. */
    AT_OR_BELOW,

    /**
     * The read is undefined, as in OPA: it goes below a ref or a comprehension of the value, or to a key that the
     * value does not have. OPA finds a key of an object of the value only if the key term is equal to the key.
     */
    UNDEFINED,
}

/** Where a read along [keys] meets the target of [lazy], or null if it does not meet it. */
private fun reach(lazy: LazyOverride, keys: List<Value?>): Reach? {
    for ((i, key) in lazy.path.withIndex()) {
        if (i == keys.size || keys[i] == null) return Reach.ABOVE
        if (keys[i] != key) return null
    }
    var t = lazy.term
    for (key in keys.drop(lazy.path.size)) {
        if (t is Ref || t is ArrayCompr || t is SetCompr || t is ObjectCompr) return Reach.UNDEFINED
        if (key == null) return Reach.AT_OR_BELOW
        t = when (t) {
            is ObjectTerm -> t.entries.firstOrNull { (k, _) -> constant(k, lazy) == key }?.second
            is ArrayTerm -> (key as? Num)?.toIntOrNull()?.let { t.items.getOrNull(it) }
            else -> return Reach.AT_OR_BELOW
        } ?: return Reach.UNDEFINED
    }
    return Reach.AT_OR_BELOW
}

/** The value of the key term [t] of [lazy] if it is a constant or a bound var. If not, null. */
private fun constant(t: Term, lazy: LazyOverride): Value? = when (t) {
    is Scalar -> t.value
    is Var -> lazy.env[t.name]
    else -> null
}

/**
 * The value of [lazy], evaluated one time in [ctx] with the vars of [LazyOverride.env]. A read of the target
 * in the value itself finds no value, also in another context.
 */
private suspend fun Evaluator.evaluate(lazy: LazyOverride, ctx: Ctx): Value? {
    if (lazy in ctx.lazyValues) return ctx.lazyValues[lazy]
    if (!ctx.query.lazyInProgress.add(lazy)) return null
    try {
        var value: Value? = null
        evalTerm(lazy.term, ctx, lazy.env) { value = it; false }
        ctx.lazyValues[lazy] = value
        return value
    } finally {
        ctx.query.lazyInProgress.remove(lazy)
    }
}

/** Returns true if the `with` value [t] has a ref or a comprehension. Then it is lazy: see [LazyOverride]. */
internal fun isLazy(t: Term): Boolean = when (t) {
    is Ref, is ArrayCompr, is SetCompr, is ObjectCompr -> true
    is ArrayTerm -> t.items.any(::isLazy)
    is SetTerm -> t.items.any(::isLazy)
    is ObjectTerm -> t.entries.any { (k, v) -> isLazy(k) || isLazy(v) }
    else -> false
}
