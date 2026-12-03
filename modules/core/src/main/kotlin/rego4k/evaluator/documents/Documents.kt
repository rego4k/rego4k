package rego4k.evaluator.documents

import rego4k.values.*
import rego4k.evaluator.Evaluation
import rego4k.evaluator.contexts.Ctx
import rego4k.optins.Rego4kVolatile

// The data document: the base data, the virtual documents of the rules, and the `with` overrides of data.

/**
 * The whole value of the data document at [prefix], or null if it is undefined. The value is cached in [ctx].
 * It is the base data merged with the virtual document of the rules (see [virtualDoc]), with the `with` overrides
 * of data applied (see [withOverrides]). At the same path, the base data has priority over a rule.
 *
 * ```rego
 * # The base data is {"example": {"limit": 10}}.
 * package example
 * allow := true
 * limit := 99
 *
 * data.example                               # {"allow": true, "limit": 10}: the base data has priority
 * data.example with data.example.limit as 5  # {"allow": true, "limit": 5}: the override has priority
 * ```
 */
@Rego4kVolatile suspend fun Evaluation.docValue(prefix: List<Value>, ctx: Ctx): Value? = ctx.docValues.getOrCompute(prefix) {
    withOverrides(prefix, ctx) {
        val node = if (prefix.all { it is Str }) root.find(prefix.map { (it as Str).value }) else null
        if (node != null) mergeBase(baseValue(prefix), virtualDoc(prefix, node, ctx)) else baseValue(prefix)
    }
}

/**
 * The base data at [prefix] with the `with` overrides of data applied, without the rules. A ref enumerates its keys
 * before the keys of the rules.
 */
@Rego4kVolatile fun Evaluation.baseDoc(prefix: List<Value>, ctx: Ctx): Value? = withOverrides(prefix, ctx) { baseValue(prefix) }

/**
 * The value [doc] at [prefix] with the `with` overrides of data, as OPA reads them (`evalResolver.Resolve`):
 * - OPA puts the overrides, the oldest first, in one replacement document. A newer override replaces an older
 *   override that it covers.
 * - If an override is at [prefix] or above it, the value is the replacement document at [prefix], without [doc].
 * - If not, the replacement document at [prefix] is merged with [doc] (see [mergeBase]). The replacement has priority.
 *
 * ```rego
 * data.a with data.a.b as 1 with data.a as {}    # {}: the newer override data.a replaces data.a.b
 * data.a with data.a as {} with data.a.b as 1    # {"b": 1}
 * data with data.a as {"x": 1}                   # The value of data.a is the base data.a merged with {"x": 1}.
 * ```
 */
private inline fun Evaluation.withOverrides(prefix: List<Value>, ctx: Ctx, doc: () -> Value?): Value? {
    if (ctx.dataOverrides.isEmpty()) return doc()
    val replacement = indexPath(ctx.dataOverrides.fold(null as Value?) { r, (path, value) -> setPath(r, path, value) }, prefix)
    return if (isOverridden(prefix, ctx)) replacement else mergeBase(replacement, doc())
}

/** The base data at [prefix], as the data store finds it (see [storeIndex]), or null if there is no base data there. */
private fun Evaluation.baseValue(prefix: List<Value>): Value? {
    var base: Value? = baseData
    for (key in prefix) base = base?.let { storeIndex(it, key) }
    return base
}

/** Returns true if a `with` override replaces the data at [prefix] or above it. */
@Rego4kVolatile fun isOverridden(prefix: List<Value>, ctx: Ctx) = ctx.dataOverrides.any { (path, _) -> startsWith(prefix, path) }

/** Returns true if the first items of [path] are the items of [start]. */
private fun startsWith(path: List<Value>, start: List<Value>) = start.size <= path.size && path.subList(0, start.size) == start

/**
 * The value of [v] at [key], as the data store of OPA finds it. The store reads each key as a string. Thus a number
 * also finds a string key of an object, and a string with an integer finds an element of an array (`util.Atoi64`).
 *
 * ```
 * storeIndex({"1": "a"}, 1)        // "a"
 * storeIndex([10, 20], "1")        // 20
 * storeIndex([10, 20], "+01.0")    // 20
 * storeIndex([10, 20], "a")        // null
 * ```
 */
@Rego4kVolatile fun storeIndex(v: Value, key: Value): Value? = v.index(key) ?: when {
    key is Num && v is Obj -> v[Str(key.toString())]
    key is Str && v is Arr -> storeArrayIndex(key.value)?.let { v.items.getOrNull(it) }
    else -> null
}

/**
 * The array index that the data store of OPA reads from the string [s], or null if it reads none: an optional sign,
 * at most 19 digits, and an optional decimal point with only zeros after it.
 */
private fun storeArrayIndex(s: String): Int? {
    val digits = Regex("""[+-]?(\d{1,19})(\.0*)?""").matchEntire(s)?.groupValues?.get(1) ?: return null
    val i = digits.toBigInteger()
    return if ((s.startsWith("-") && i.signum() != 0) || i > Int.MAX_VALUE.toBigInteger()) null else i.toInt()
}

/**
 * Merges the [base] data and the [virtual] document at the same path, as OPA's `merge`. If both are objects, the merge
 * is key by key. If not, the base data has priority.
 *
 * ```
 * mergeBase({"limit": 10}, {"allow": true, "limit": 99})    // {"allow": true, "limit": 10}
 * mergeBase(5, {"allow": true})                             // 5
 * ```
 */
@Rego4kVolatile fun mergeBase(base: Value?, virtual: Value?): Value? = when {
    base == null -> virtual
    virtual == null -> base
    base is Obj && virtual is Obj -> {
        var out: Obj = virtual
        for ((k, bv) in base.entries) out = out.with(k, mergeBase(bv, out[k])!!)
        out
    }
    else -> base
}
