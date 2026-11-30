package rego4k.evaluator.documents

import rego4k.values.*
import rego4k.evaluator.Evaluator
import rego4k.evaluator.contexts.Ctx

// The data document: the base data, the virtual documents of the rules, and the `with` overrides of data.

/**
 * The whole value of the data document at [prefix], or null if it is undefined. The value is cached in [ctx].
 * It is the base data merged with the virtual document of the rules (see [virtualDoc]), with the `with` overrides
 * of data applied. At the same path, the base data has priority over a rule.
 *
 * ```rego
 * # The base data is {"example": {"limit": 10}}.
 * package example
 * allow := true
 * limit := 99
 *
 * data.example                               # {"allow": true, "limit": 10}: the base data has priority
 * data.example with data.example.limit as 5  # {"allow": true, "limit": 5}: the override is patched in
 * ```
 */
internal fun Evaluator.docValue(prefix: List<Value>, ctx: Ctx): Value? =
    ctx.docValues.getOrCompute(prefix) { computeDocValue(prefix, ctx) }

/**
 * Computes [docValue]. If an override is at [prefix] or above it, the value comes from the newest such override.
 * If not, the value is the base data and the rules. Then the overrides below [prefix] that are newer are patched in,
 * the oldest first. Thus a newer override replaces an older override that it covers.
 *
 * ```rego
 * data.a with data.a.b as 1 with data.a as {}    # {}: the newer override data.a replaces data.a.b
 * data.a with data.a as {} with data.a.b as 1    # {"b": 1}
 * ```
 */
internal fun Evaluator.computeDocValue(prefix: List<Value>, ctx: Ctx): Value? {
    val coveringIndex = ctx.dataOverrides.indexOfLast { (path, _) -> startsWith(prefix, path) }
    val v = if (coveringIndex >= 0) ctx.dataOverrides[coveringIndex].let { (path, value) -> indexPath(value, prefix.subList(path.size, prefix.size)) }
    else baseAndVirtualDoc(prefix, ctx)
    return ctx.dataOverrides.drop(coveringIndex + 1)
        .filter { (path, _) -> path.size > prefix.size && startsWith(path, prefix) }
        .fold(v) { doc, (path, value) -> setPath(doc, path.subList(prefix.size, path.size), value) }
}

/** The base data at [prefix], merged with the virtual document of the rule node at [prefix], if there is one. */
private fun Evaluator.baseAndVirtualDoc(prefix: List<Value>, ctx: Ctx): Value? {
    var base: Value? = baseData
    for (key in prefix) base = base?.let { storeIndex(it, key) }
    val node = if (prefix.all { it is Str }) root.find(prefix.map { (it as Str).value }) else null
    return if (node != null) mergeBase(base, virtualDoc(prefix, node, ctx)) else base
}

/** Returns true if a `with` override replaces the data at [prefix] or above it. */
internal fun Evaluator.isOverridden(prefix: List<Value>, ctx: Ctx) = ctx.dataOverrides.any { (path, _) -> startsWith(prefix, path) }

/** Returns true if the first items of [path] are the items of [start]. */
private fun startsWith(path: List<Value>, start: List<Value>) = start.size <= path.size && path.subList(0, start.size) == start

/**
 * The value of [v] at [key], as the data store finds it. The store uses string keys for objects.
 * Thus `data.users[1]` also finds `data.users["1"]`.
 */
internal fun Evaluator.storeIndex(v: Value, key: Value): Value? =
    v.index(key) ?: if (key is Num && v is Obj) v[Str(key.toString())] else null

/**
 * Merges the [base] data and the [virtual] document at the same path. If both are objects, the merge is key by key.
 * If not, the base data has priority.
 *
 * ```
 * mergeBase({"limit": 10}, {"allow": true, "limit": 99})    // {"allow": true, "limit": 10}
 * mergeBase(5, {"allow": true})                             // 5
 * ```
 */
internal fun Evaluator.mergeBase(base: Value?, virtual: Value?): Value? = when {
    base == null -> virtual
    virtual == null -> base
    base is Obj && virtual is Obj -> {
        var out: Obj = virtual
        for ((k, bv) in base.entries) out = out.with(k, mergeBase(bv, out[k])!!)
        out
    }
    else -> base
}
