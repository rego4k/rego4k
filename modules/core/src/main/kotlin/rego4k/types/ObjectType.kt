package rego4k.types

import rego4k.values.Arr
import rego4k.values.Null
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/**
 * The type of an object. A key of [static] has the type of its value. Other keys have the type of the first part of [dynamic],
 * and their values have the type of its second part. If [dynamic] is null, the object has only the static keys.
 * For example, `{"a": 1}` is `object<a: number>`.
 */
class ObjectType(static: List<Pair<Value, Type?>>, val dynamic: Pair<Type?, Type?>?) : Type {
    /** The static keys and their types, in the order of the keys. */
    val static: List<Pair<Value, Type?>> = static.sortedBy { it.first }

    override val order get() = 5

    /** The type of the value at [key], or null if the object cannot have that key. */
    fun select(key: Value): Type? =
        static.firstOrNull { it.first == key }?.second ?: dynamic?.takeIf { (k, _) -> contains(k, Type.of(key)) }?.second

    override fun equals(other: Any?) = other is ObjectType && static == other.static && dynamic == other.dynamic
    override fun hashCode() = static.hashCode() * 31 + dynamic.hashCode()

    override fun toString(): String {
        val props = static.joinToString(", ") { (k, v) -> "${keyText(k)}: ${v ?: "???"}" }
        return "object" + (if (static.isEmpty()) "" else "<$props>") + (dynamic?.let { (k, v) -> "[${k ?: "???"}: ${v ?: "???"}]" } ?: "")
    }
}

/** A static key of an object type, as OPA prints it with Go's `%v`. The key is a JSON value. */
internal fun keyText(key: Value): String = when (key) {
    is Str -> key.value
    is Null -> "<nil>"
    is Arr -> key.items.joinToString(" ", "[", "]", transform = ::keyText)
    is Obj -> key.entries.joinToString(" ", "map[", "]") { (k, v) -> "${keyText(k)}:${keyText(v)}" }
    else -> key.toString()
}
