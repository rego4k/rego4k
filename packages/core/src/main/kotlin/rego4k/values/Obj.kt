package rego4k.values

import java.util.TreeMap
import rego4k.evaluator.invoke

/** A Rego object. A key can be any value. Iteration uses the key order. */
class Obj private constructor(private val map: TreeMap<Value, Value>) : Value() {
    override val sortOrder = 8
    override val typeName = "object"

    val size get() = map.size
    val keys: Set<Value> get() = map.keys
    val entries: Set<Map.Entry<Value, Value>> get() = map.entries
    operator fun get(key: Value): Value? = map[key]
    operator fun get(key: String): Value? = map[Str(key)]
    operator fun contains(key: Value) = map.containsKey(key)
    fun isEmpty() = map.isEmpty()

    fun with(key: Value, value: Value): Obj = Obj(TreeMap(map).apply { put(key, value) })
    fun without(key: Value): Obj = Obj(TreeMap(map).apply { remove(key) })

    override fun compareSameType(other: Value): Int {
        val a = map.entries.iterator()
        val b = (other as Obj).map.entries.iterator()
        while (a.hasNext() && b.hasNext()) {
            val x = a.next()
            val y = b.next()
            x.key.compareTo(y.key).let { if (it != 0) return it }
            x.value.compareTo(y.value).let { if (it != 0) return it }
        }
        return map.size.compareTo(other.map.size)
    }

    override fun equals(other: Any?) = other is Obj && other.map == map
    override fun hashCode() = map.hashCode()

    companion object {
        val EMPTY = Obj(TreeMap())
        operator fun invoke(entries: Iterable<Pair<Value, Value>>) = Obj(TreeMap<Value, Value>().apply { entries.forEach { put(it.first, it.second) } })
        fun of(vararg entries: Pair<String, Value>) = Obj(entries.map { Str(it.first) to it.second })
    }
}
