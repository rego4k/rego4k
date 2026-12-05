package rego4k.values

import java.util.TreeSet

/**
 * A Rego set. Iteration uses the value order. The constructor is private, because the set must own its `TreeSet`. If a
 * caller kept the `TreeSet` and changed it, the set would change.
 */
class SetV private constructor(private val set: TreeSet<Value>, private val hash: CollectionHash) : Value(hash.isDeferred), Iterable<Value> {
    private constructor(set: TreeSet<Value>) : this(set, CollectionHash.ofSet(set))

    override val sortOrder = 9
    override val typeName = "set"

    val size get() = set.size
    operator fun contains(v: Value) = set.contains(v)
    override fun iterator(): Iterator<Value> = set.iterator()
    fun toSet(): Set<Value> = set
    fun isEmpty() = set.isEmpty()

    override fun equals(other: Any?) = other is SetV && hash.canEqual(other.hash) && compareTo(other) == 0
    override fun hashCode() = if (deferred) set.hashCode() else hash.value

    companion object {
        @JvmField val EMPTY = SetV(TreeSet())
        @JvmStatic @JvmName("from") operator fun invoke(items: Iterable<Value>) = SetV(TreeSet<Value>().apply { addAll(items) })
        @JvmStatic fun of(vararg items: Value) = SetV(items.asIterable())
    }
}
