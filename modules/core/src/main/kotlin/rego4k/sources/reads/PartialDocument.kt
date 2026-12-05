package rego4k.sources.reads

import rego4k.values.Arr
import rego4k.values.Null
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.SetV
import rego4k.values.Str
import rego4k.values.Value

/**
 * The document [root] (`input` or `data`) with only the parts that these reads show, or null if the document is absent. An
 * evaluation that reads only these parts gives the same result with it as with the whole document. A part that the
 * policy did not read, but that counts for the keys or the size of its parent, is `null`.
 */
fun List<Read>.document(root: String): Value? {
    val tree = Part()
    for (read in this) if (read.root == root) read.path.fold(tree) { part, key -> part.children.getOrPut(key) { Part() } }.reads[read.aspect] = read.value
    return tree.value()
}

/** The reads of one node, and the parts below it. */
private class Part {
    val reads = HashMap<Aspect, Value?>()
    val children = LinkedHashMap<Value, Part>()

    fun value(): Value? {
        reads[Aspect.VALUE]?.let { return it }
        if (reads[Aspect.TYPE] == Str("array")) return array()
        if (Aspect.TYPE in reads || Aspect.KEYS in reads || children.isNotEmpty()) return obj()
        return null
    }

    private fun obj(): Obj {
        val known = children.mapValues { it.value.value() }.filterValues { it != null }.map { it.key to it.value!! }
        val keys = (reads[Aspect.KEYS] as SetV?)?.map { it to Null }.orEmpty()
        val size = (reads[Aspect.SIZE] as Num?)?.value?.toInt() ?: 0
        val unread = if (keys.isEmpty()) unreadKeys().take(maxOf(0, size - known.size)).map { it to Null }.toList() else emptyList()
        return Obj(keys + unread + known)
    }

    /** Keys that no read of this part names. */
    private fun unreadKeys(): Sequence<Value> = generateSequence(0) { it + 1 }.map { Str("unread$it") }.filter { it !in children }

    private fun array(): Arr {
        val items = children.mapNotNull { (index, part) -> part.value()?.let { (index as Num).value.toInt() to it } }.toMap()
        val size = (reads[Aspect.SIZE] as Num?)?.value?.toInt() ?: ((items.keys.maxOrNull() ?: -1) + 1)
        return Arr(List(size) { items[it] ?: Null })
    }
}
