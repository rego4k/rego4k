package rego4k.evaluator.documents

import rego4k.ast.terms.*
import rego4k.values.Num
import rego4k.values.Value
import rego4k.values.index
import rego4k.evaluator.Evaluator
import rego4k.evaluator.evalTerm
import rego4k.evaluator.constantValue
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

/**
 * Returns true if a read along [keys] meets the target [path] of a lazy override: the read is at the target, above it
 * or below it. A key is null if it is not known before the read. It agrees with each key of the path.
 */
internal fun meets(path: List<Value>, keys: List<Value?>) = path.zip(keys).all { (p, key) -> key == null || key == p }

/**
 * The term that OPA's rule index finds at [keys] of [root] (`input` or `data`) in [ctx], where a lazy override of
 * [root] [meets] the read, or null if the read is undefined. The index does not evaluate the lazy value:
 * - It finds a ref or a comprehension of the value as a term, which is defined, but equal to no constant.
 * - It finds a constant part of the value as a [Scalar] with its value.
 * - Above the target, it finds objects that hold the value.
 *
 * ```rego
 * r := 1 if input.x == 1
 * [y | y := r with input.x as data.d.a]          # []: the index finds the ref data.d.a, which is not equal to 1
 * [y | y := r with input as {"x": 1, "y": data.nope}]  # [1]: the index finds the constant 1
 * ```
 */
internal fun indexTerm(root: String, keys: List<Value>, ctx: Ctx): Term? {
    val lazy = ctx.lazyOverrides.first { it.root == root && meets(it.path, keys) }
    if (keys.size < lazy.path.size) return makeTree(lazy.path.subList(keys.size, lazy.path.size), lazy.term)
    var t = lazy.term
    for (key in keys.subList(lazy.path.size, keys.size)) t = part(lazy, t, key) ?: return null
    return constantValue(t, lazy.env)?.let(::Scalar) ?: t
}

/**
 * The part at [key] of the part [t] of the value of [lazy], as OPA finds it in the term (`Find`), or null if there is
 * none. In an object, a key term must be equal to [key]: a key term with a ref is equal to no key. A constant gives
 * the part of its value. A ref or a comprehension has no parts.
 */
private fun part(lazy: LazyOverride, t: Term, key: Value): Term? {
    constantValue(t, lazy.env)?.let { return it.index(key)?.let(::Scalar) }
    return when (t) {
        is ObjectTerm -> t.entries.firstOrNull { (k, _) -> constantValue(k, lazy.env) == key }?.second
        is ArrayTerm -> (key as? Num)?.toIntOrNull()?.let { t.items.getOrNull(it) }
        is SetTerm -> t.items.firstOrNull { constantValue(it, lazy.env) == key }
        else -> null
    }
}

/** The term [t] in objects along [keys], as OPA makes the parts of a document above the target of a `with` (`makeTree`). */
private fun makeTree(keys: List<Value>, t: Term): Term = keys.foldRight(t) { key, child -> ObjectTerm(listOf(Scalar(key) to child)) }

/** Returns true if the `with` value [t] has a ref or a comprehension. Then it is lazy: see [LazyOverride]. */
internal fun isLazy(t: Term): Boolean = when (t) {
    is Ref, is ArrayCompr, is SetCompr, is ObjectCompr -> true
    is ArrayTerm -> t.items.any(::isLazy)
    is SetTerm -> t.items.any(::isLazy)
    is ObjectTerm -> t.entries.any { (k, v) -> isLazy(k) || isLazy(v) }
    else -> false
}
