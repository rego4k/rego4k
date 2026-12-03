package rego4k.bundles.shaking.datafiles

import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/**
 * The parts of [value] at [paths], and the values below them. [paths] are relative to [value].
 * If no part of [value] is at [paths], returns null.
 *
 * ```
 * shakenData({"admins": ["alice"], "auditors": ["bob"], "limits": {"max": 3, "min": 1}}, [["admins"], ["limits", "max"]])
 * // {"admins": ["alice"], "limits": {"max": 3}}
 * ```
 */
@Rego4kVolatile fun shakenData(value: Value, paths: List<List<String>>): Value? {
    if (paths.any { it.isEmpty() }) return value
    if (value !is Obj) return null
    val entries = paths.groupBy({ it.first() }, { it.drop(1) }).mapNotNull { (key, rest) ->
        value[key]?.let { shakenData(it, rest) }?.let { Str(key) to it }
    }
    return if (entries.isEmpty()) null else Obj(entries)
}
