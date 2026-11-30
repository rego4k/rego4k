package rego4k.values

import java.util.TreeSet
import rego4k.evaluator.invoke

class SetV private constructor(private val set: TreeSet<Value>) : Value(), Iterable<Value> {
    override val sortOrder = 9
    override val typeName = "set"

    val size get() = set.size
    operator fun contains(v: Value) = set.contains(v)
    override fun iterator(): Iterator<Value> = set.iterator()
    fun toSet(): Set<Value> = set
    fun isEmpty() = set.isEmpty()

    private val hash = set.hashCode() // The items are complete, so the hash needs no recursion.

    override fun equals(other: Any?) = other is SetV && other.hash == hash && compareTo(other) == 0
    override fun hashCode() = hash

    companion object {
        val EMPTY = SetV(TreeSet())
        operator fun invoke(items: Iterable<Value>) = SetV(TreeSet<Value>().apply { addAll(items) })
        fun of(vararg items: Value) = SetV(items.asIterable())
    }
}
