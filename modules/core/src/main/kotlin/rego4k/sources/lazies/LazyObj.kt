package rego4k.sources.lazies

import rego4k.values.Obj
import rego4k.values.Value
import java.util.TreeSet

/** An object of a [document] at [path]. It reads its keys, its size and each child only when a caller asks for them. */
class LazyObj internal constructor(private val document: LazyDocument, private val path: List<Value>, private val keysOf: () -> Set<Value>) : Obj() {
    private val children = HashMap<Value, Value?>()
    private val sorted by lazy(LazyThreadSafetyMode.NONE) { TreeSet(keysOf()) }
    private val recordedKeys by lazy(LazyThreadSafetyMode.NONE) { document.keys(path) { sorted } }
    private val recordedSize by lazy(LazyThreadSafetyMode.NONE) { document.size(path) { sorted.size } }

    override val size: Int get() = recordedSize
    override val keys: Set<Value> get() = recordedKeys
    override val entries: Set<Map.Entry<Value, Value>> get() = LazyEntries(this)

    override fun get(key: Value): Value? {
        if (key !in children) children[key] = document.read(path + key)
        return children[key]
    }

    override fun contains(key: Value): Boolean = get(key) != null
    override fun isEmpty(): Boolean = size == 0
    override fun with(key: Value, value: Value): Obj = OverriddenObj(this, mapOf(key to value))
    override fun without(key: Value): Obj = OverriddenObj(this, mapOf(key to null))

    /** The child at [key], which is one of the [keys]. */
    internal fun child(key: Value): Value = get(key) ?: throw document.missing(path + key)
}
