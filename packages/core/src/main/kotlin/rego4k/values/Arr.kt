package rego4k.values

class Arr(val items: List<Value>) : Value(), Iterable<Value> by items {
    constructor(vararg items: Value) : this(items.toList())

    override val sortOrder = 7
    override val typeName = "array"
    val size get() = items.size
    operator fun get(i: Int) = items[i]

    override fun compareSameType(other: Value) = compareLists(items, (other as Arr).items)
    override fun equals(other: Any?) = other is Arr && other.items == items
    override fun hashCode() = items.hashCode()

    companion object {
        val EMPTY = Arr(emptyList())
    }
}
