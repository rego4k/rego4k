package rego4k.value

import rego4k.encoding.RegoText

/**
 * A Rego value. Values are immutable. They have a total order, which is the same as the OPA order:
 * null < boolean < number < string < array < object < set.
 */
sealed class Value : Comparable<Value> {
    internal abstract val sortOrder: Int

    override fun compareTo(other: Value): Int {
        if (this === other) return 0
        val c = sortOrder.compareTo(other.sortOrder)
        return if (c != 0) c else compareSameType(other)
    }

    internal abstract fun compareSameType(other: Value): Int

    /** The Rego type name, as `type_name` returns it. */
    abstract val typeName: String

    override fun toString(): String = RegoText.format(this)
}

/** Compares two lists element by element. If one list is a prefix of the other, the shorter list comes first. */
internal fun compareLists(a: List<Value>, b: List<Value>): Int {
    for (i in 0 until minOf(a.size, b.size)) {
        val c = a[i].compareTo(b[i])
        if (c != 0) return c
    }
    return a.size.compareTo(b.size)
}

/**
 * Returns `v[key]` as Rego indexes it. Rego indexes an array by integer position and an object by key.
 * Rego indexes a set by membership, and the result is the key itself.
 * If there is no such element, returns null.
 */
fun Value.index(key: Value): Value? = when (this) {
    is Arr -> (key as? Num)?.toIntOrNull()?.let { if (it in 0..<size) this[it] else null }
    is Obj -> this[key]
    is SetV -> if (key in this) key else null
    else -> null
}
