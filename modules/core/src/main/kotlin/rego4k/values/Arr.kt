package rego4k.values

class Arr(val items: List<Value>) : Value(), Iterable<Value> by items {
    constructor(vararg items: Value) : this(items.toList())

    override val sortOrder = 7
    override val typeName = "array"
    val size get() = items.size
    operator fun get(i: Int) = items[i]

    private val hash =
        items.hashCode() // The items are complete, so the hash needs no recursion.

    override fun equals(other: Any?) =
        other is Arr && other.hash == hash && compareTo(other) == 0

    override fun hashCode() = hash

    companion object {
        val EMPTY = Arr(emptyList())
    }
}
