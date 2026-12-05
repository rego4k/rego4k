package rego4k.values

import rego4k.optins.Rego4kVolatile
import java.util.TreeMap

/**
 * A Rego object. A key can be any value. Iteration uses the key order.
 *
 * The constructors with a map are private, because the object must own its map. If a caller kept the map and changed it, the
 * object would change.
 *
 * A subclass is a lazy object: it overrides each open member, and it reads its entries only when a caller asks for them.
 */
open class Obj private constructor(private val map: TreeMap<Value, Value>, private val hash: CollectionHash) : Value(hash.isDeferred) {
    private constructor(map: TreeMap<Value, Value>) : this(map, CollectionHash.ofMap(map))

    /** A lazy object. The subclass gives the entries. */
    @Rego4kVolatile protected constructor() : this(NO_ENTRIES, CollectionHash.DEFERRED)

    override val sortOrder = 8
    override val typeName = "object"

    open val size get() = map.size
    open val keys: Set<Value> get() = map.keys
    open val entries: Set<Map.Entry<Value, Value>> get() = map.entries
    open operator fun get(key: Value): Value? = map[key]
    operator fun get(key: String): Value? = get(Str(key))
    open operator fun contains(key: Value) = map.containsKey(key)
    open fun isEmpty() = map.isEmpty()

    open fun with(key: Value, value: Value): Obj = Obj(TreeMap(map).apply { put(key, value) })
    open fun without(key: Value): Obj = Obj(TreeMap(map).apply { remove(key) })

    final override fun equals(other: Any?) = other is Obj && hash.canEqual(other.hash) && compareTo(other) == 0
    final override fun hashCode() = if (deferred) entries.sumOf { (key, value) -> key.hashCode() xor value.hashCode() } else hash.value

    companion object {
        private val NO_ENTRIES = TreeMap<Value, Value>()
        @JvmField val EMPTY = Obj(TreeMap())
        @JvmStatic @JvmName("from") operator fun invoke(entries: Iterable<Pair<Value, Value>>) = Obj(TreeMap<Value, Value>().apply { entries.forEach { put(it.first, it.second) } })
        @JvmStatic fun of(vararg entries: Pair<String, Value>) = Obj(entries.map { Str(it.first) to it.second })
    }
}
