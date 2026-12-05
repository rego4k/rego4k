package rego4k.values

/**
 * A Rego array.
 *
 * The constructor with a [hash] is private, because a wrong hash breaks `equals`.
 */
class Arr private constructor(val items: List<Value>, private val hash: CollectionHash) : Value(hash.isDeferred), Iterable<Value> by items {
    constructor(items: List<Value>) : this(items, CollectionHash.ofList(items))
    constructor(vararg items: Value) : this(items.toList())

    override val sortOrder = 7
    override val typeName = "array"
    val size get() = items.size
    operator fun get(i: Int) = items[i]

    override fun equals(other: Any?) =
        other is Arr && hash.canEqual(other.hash) && compareTo(other) == 0

    override fun hashCode() = if (deferred) items.hashCode() else hash.value

    companion object {
        val EMPTY = Arr(emptyList())
    }
}
