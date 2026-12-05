package rego4k.sources.lazies

import rego4k.values.Obj
import rego4k.values.Value

/** The entries of a lazy [obj] in the order of the keys. An entry reads its value only when a caller asks for it. */
internal class LazyEntries(private val obj: Obj) : AbstractSet<Map.Entry<Value, Value>>() {
    private val keys = obj.keys

    override val size: Int get() = keys.size

    override fun iterator(): Iterator<Map.Entry<Value, Value>> = keys.asSequence().map { Entry(obj, it) }.iterator()

    private class Entry(private val obj: Obj, override val key: Value) : Map.Entry<Value, Value> {
        override val value: Value get() = if (obj is LazyObj) obj.child(key) else obj[key]!!
    }
}
