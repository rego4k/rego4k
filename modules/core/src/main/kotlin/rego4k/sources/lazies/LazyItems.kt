package rego4k.sources.lazies

import rego4k.values.Num
import rego4k.values.Value

/** The items of a lazy array of a [document] at [path]. Each item is read only when a caller asks for it. */
internal class LazyItems(private val document: LazyDocument, private val path: List<Value>, private val sizeOf: () -> Int) : AbstractList<Value>() {
    private val items = HashMap<Int, Value>()

    override val size: Int by lazy(LazyThreadSafetyMode.NONE) { document.size(path, sizeOf) }

    override fun get(index: Int): Value = items.getOrPut(index) {
        val item = path + Num(index)
        document.read(item) ?: throw document.missing(item)
    }
}
