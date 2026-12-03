package rego4k.debugger.pages

import rego4k.debugger.models.JsonTree
import rego4k.debugger.models.TreeRow
import rego4k.encodings.JsonWriter
import rego4k.values.Arr
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.SetV
import rego4k.values.Str
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/**
 * The rows of the JSON [document], or no rows if there is no document. The rows at [hit] and below it are [TreeRow.hit],
 * and the rows at [changed] and below it are [TreeRow.changed]. A set shows as an array, as in JSON.
 *
 * A loop with a stack walks the document, so a deep document does not overflow the stack.
 */
@Rego4kVolatile fun jsonTree(document: Value?, hit: List<Value>?, changed: List<Value>?): JsonTree {
    val rows = ArrayList<TreeRow>()
    fun row(depth: Int, key: String?, text: String, path: List<Value>) =
        rows.add(TreeRow(depth, key, text, path.startsWith(hit), path.startsWith(changed)))

    // Each item is a value to show, or the end of a collection.
    val pending = ArrayDeque<Item>()
    document?.let { pending.addLast(Item.Member(it, emptyList(), null, last = true)) }
    while (pending.isNotEmpty()) {
        when (val item = pending.removeLast()) {
            is Item.End -> row(item.path.size, null, item.text, item.path)
            is Item.Member -> {
                val depth = item.path.size
                val comma = if (item.last) "" else ","
                val children = children(item.value)
                when {
                    children == null -> row(depth, item.key, JsonWriter.write(item.value, escapeHtml = false).toString() + comma, item.path)
                    children.isEmpty() -> row(depth, item.key, (if (item.value is Obj) "{}" else "[]") + comma, item.path)
                    else -> {
                        val (open, close) = if (item.value is Obj) "{" to "}" else "[" to "]"
                        row(depth, item.key, open, item.path)
                        pending.addLast(Item.End(item.path, close + comma))
                        children.asReversed().forEachIndexed { i, (k, v) ->
                            val key = if (item.value is Obj) keyText(k) else null
                            pending.addLast(Item.Member(v, item.path + k, key, last = i == 0))
                        }
                    }
                }
            }
        }
    }
    return JsonTree(rows)
}

private sealed interface Item {
    /** A [value] at its [path], with the JSON text of its [key] in an object, and whether it is the [last] item of its collection. */
    class Member(val value: Value, val path: List<Value>, val key: String?, val last: Boolean) : Item

    /** The end of the collection at [path], with its [text], for example `],`. */
    class End(val path: List<Value>, val text: String) : Item
}

/** The keys and the values of a collection, or null if [v] is not a collection. An array has the keys 0, 1, 2 and so on. */
private fun children(v: Value): List<Pair<Value, Value>>? = when (v) {
    is Obj -> v.entries.map { (key, value) -> key to value }
    is Arr -> v.items.mapIndexed { i, item -> Num(i) to item }
    is SetV -> v.mapIndexed { i, item -> Num(i) to item }
    else -> null
}

/** The JSON text of a [key] of an object. A key that is not a string becomes the string of its JSON text, as in JSON. */
private fun keyText(key: Value): String =
    JsonWriter.write(key as? Str ?: Str(JsonWriter.write(key, escapeHtml = false).toString()), escapeHtml = false).toString()

/** True if [prefix] is not null, and this path starts with it. */
private fun List<Value>.startsWith(prefix: List<Value>?): Boolean = prefix != null && prefix.size <= size && prefix == subList(0, prefix.size)
