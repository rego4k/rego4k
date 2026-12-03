package rego4k.evaluator.documents

import rego4k.values.*
import rego4k.optins.Rego4kVolatile

// Functions on values that the evaluation uses. They do not need the evaluator.

/**
 * Calls [f] with each key and value of [collection], in order, as `some key, value in collection` sees them.
 * If [f] returns false, stops and returns false. A value that is not a collection has no entries.
 *
 * ```rego
 * some k, v in ["a", "b"]           # (0, "a"), (1, "b")
 * some k, v in {"x": 1}             # ("x", 1)
 * some k, v in {"a", "b"}           # ("a", "a"), ("b", "b"): the key of a set member is the member
 * ```
 */
@Rego4kVolatile inline fun forEachKeyValue(collection: Value, f: (key: Value, value: Value) -> Boolean): Boolean {
    when (collection) {
        is Arr -> collection.items.forEachIndexed { i, v -> if (!f(Num(i), v)) return false }
        is Obj -> for ((key, v) in collection.entries.toList()) if (!f(key, v)) return false
        is SetV -> for (v in collection.toList()) if (!f(v, v)) return false
        else -> {}
    }
    return true
}

/**
 * The value at [path] inside [v], or null if there is no value there.
 * For example, the value at `["a", 0]` inside `{"a": [7]}` is `7`.
 */
@Rego4kVolatile fun indexPath(v: Value?, path: List<Value>): Value? {
    var cur = v
    for (p in path) cur = (cur ?: return null).index(p)
    return cur
}

/**
 * A copy of [v] with [value] at [path]. The function makes objects for the missing parts of the path.
 * If a part of the path is not an object, the function replaces it with an object.
 * For example, `setPath({"a": 1}, ["b", "c"], 2)` is `{"a": 1, "b": {"c": 2}}`. A `with` uses it to change the input.
 */
@Rego4kVolatile fun setPath(v: Value?, path: List<Value>, value: Value): Value {
    if (path.isEmpty()) return value
    val obj = v as? Obj ?: Obj.EMPTY
    return obj.with(path[0], setPath(obj[path[0]], path.subList(1, path.size), value))
}
