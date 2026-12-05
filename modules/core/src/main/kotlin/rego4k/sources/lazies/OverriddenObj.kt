package rego4k.sources.lazies

import rego4k.values.Obj
import rego4k.values.Value
import java.util.TreeSet

/**
 * The lazy object [base] with the [overrides] of a `with`: the value of a key, or null for a key that the object does not
 * have. A read of an overridden key does not read the [base].
 */
class OverriddenObj internal constructor(private val base: Obj, private val overrides: Map<Value, Value?>) : Obj() {
    override val keys: Set<Value>
        get() = TreeSet(base.keys).apply { for ((key, value) in overrides) if (value == null) remove(key) else add(key) }

    override val size: Int get() = keys.size
    override val entries: Set<Map.Entry<Value, Value>> get() = LazyEntries(this)
    override fun get(key: Value): Value? = if (key in overrides) overrides[key] else base[key]
    override fun contains(key: Value): Boolean = get(key) != null
    override fun isEmpty(): Boolean = keys.isEmpty()
    override fun with(key: Value, value: Value): Obj = OverriddenObj(base, overrides + (key to value))
    override fun without(key: Value): Obj = OverriddenObj(base, overrides + (key to null))
}
