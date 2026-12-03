package rego4k.values

import rego4k.optins.Rego4kVolatile

/**
 * A Rego value. Values are immutable. They have a total order, which is the same as the OPA order:
 * null < boolean < number < string < array < object < set.
 */
sealed class Value : Comparable<Value> {
    @Rego4kVolatile abstract val sortOrder: Int

    /**
     * Compares two values of the same type by their content, and two collections element by element (see [elements]).
     * If the elements of one collection are a prefix of the elements of the other, the shorter collection comes first.
     * The function uses a loop and a stack, not recursion, so a value can have any depth of nesting.
     */
    override fun compareTo(other: Value): Int {
        val open = ArrayList<Pair<Iterator<Value>, Iterator<Value>>>() // the elements of the collections that the loop compares
        var a = this
        var b = other
        while (true) {
            if (a !== b) {
                val c = a.sortOrder.compareTo(b.sortOrder)
                if (c != 0) return c
                when (a) {
                    is Null -> {}
                    is Bool -> a.value.compareTo((b as Bool).value).let { if (it != 0) return it }
                    is Num -> a.value.compareTo((b as Num).value).let { if (it != 0) return it }
                    is Str -> a.compareBytes(b as Str).let { if (it != 0) return it }
                    is Arr, is Obj, is SetV -> open += a.elements() to b.elements()
                }
            }
            while (true) {
                val (x, y) = open.lastOrNull() ?: return 0
                if (x.hasNext() && y.hasNext()) {
                    a = x.next()
                    b = y.next()
                    break
                }
                if (x.hasNext()) return 1
                if (y.hasNext()) return -1
                open.removeLast()
            }
        }
    }

    /** The elements of a collection, in the order that [compareTo] compares them. An object gives a key, its value, the next key, ... */
    private fun elements(): Iterator<Value> = when (this) {
        is Arr -> items.iterator()
        is SetV -> iterator()
        is Obj -> entries.asSequence().flatMap { sequenceOf(it.key, it.value) }.iterator()
        else -> emptyList<Value>().iterator()
    }

    /** The Rego type name, as `type_name` returns it. */
    abstract val typeName: String

    override fun toString(): String = RegoText.format(this)
}

/**
 * Returns `v[key]` as Rego indexes it. Rego indexes an array by integer position and an object by key.
 * Rego indexes a set by membership, and the result is the key itself.
 * If there is no such element, returns null.
 * As in OPA, the text of an array index must be an integer without an exponent (see [Num.toInt64OrNull]):
 * `[1, 2][1.0]` is 2, but `[1, 2][1e0]` is undefined.
 */
fun Value.index(key: Value): Value? = when (this) {
    is Arr -> (key as? Num)?.toInt64OrNull()?.let { if (it in 0..<size) this[it.toInt()] else null }
    is Obj -> this[key]
    is SetV -> if (key in this) key else null
    else -> null
}
