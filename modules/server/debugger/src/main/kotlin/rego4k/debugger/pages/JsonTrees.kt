package rego4k.debugger.pages

import rego4k.debugger.models.JsonTree
import rego4k.debugger.models.Toggle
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
 * The tree of the JSON [document] (see [JsonTree]), with the toggle [scope]: the members of the document, or one row if
 * it is not a collection, or no rows if there is no document. See [tree] for the other parameters.
 */
@Rego4kVolatile fun jsonTree(
    toggles: Toggles,
    scope: String,
    initially: Boolean,
    document: Value?,
    hit: List<Value>?,
    changed: List<Value>?,
    reveal: List<Value>?,
    read: (List<Value>) -> Boolean = { false },
): JsonTree {
    val members = document?.let(::members)
    val roots = when {
        document == null -> emptyList()
        members.isNullOrEmpty() -> listOf(TreeRoot(null, document, emptyList()))
        else -> members.map { (key, value) -> TreeRoot(keyText(key), value, listOf(key)) }
    }
    return tree(toggles, scope, initially, roots, hit, changed, reveal, read)
}

/** A row at depth 0 of a [JsonTree]: a member with its [key], its [value] at the [path], and the [title] of its row. */
@Rego4kVolatile class TreeRoot(val key: String?, val value: Value, val path: List<Value>, val title: String? = null)

/**
 * The tree of the [roots] and their members, with the toggle [scope] of [toggles], open [initially]. The rows at [hit]
 * and below it are [TreeRow.hit], and the rows at [changed] and below it are [TreeRow.changed]. A row is [TreeRow.read]
 * if [read] is true for its path. The tree reveals the
 * row at [reveal]: the scope and each collection that holds the row are open. A set shows as an array, as in JSON.
 *
 * The toggle of a collection has a name from the scope and the path of the collection. Thus a collection keeps its
 * state from one step to the next. A loop with a stack walks the documents, so a deep document does not overflow the
 * stack.
 */
@Rego4kVolatile fun tree(
    toggles: Toggles,
    scope: String,
    initially: Boolean,
    roots: List<TreeRoot>,
    hit: List<Value>?,
    changed: List<Value>?,
    reveal: List<Value>?,
    read: (List<Value>) -> Boolean = { false },
): JsonTree {
    val rows = ArrayList<TreeRow>()
    val pending = ArrayDeque<Item>()
    for (root in roots.asReversed()) pending.addLast(Item(root, emptyList()))
    while (pending.isNotEmpty()) {
        val (root, shownBy) = pending.removeLast()
        val members = members(root.value)?.takeIf { it.isNotEmpty() }
        val toggle = members?.let {
            val holds = reveal != null && reveal.size > root.path.size && reveal.startsWith(root.path)
            toggles.toggle(toggleName(scope, root.path), initially = false, revealed = holds)
        }
        rows += TreeRow(shownBy.size, root.key, preview(root.value), root.path.startsWith(hit), root.path.startsWith(changed), toggle, shownBy, root.title, read(root.path))
        if (toggle != null) {
            for ((key, value) in members.asReversed()) {
                val text = if (root.value is Obj) keyText(key) else JsonWriter.write(key, escapeHtml = false).toString()
                pending.addLast(Item(TreeRoot(text, value, root.path + key), shownBy + toggle))
            }
        }
    }
    return JsonTree(toggles.toggle(scope, initially, revealed = reveal != null), rows)
}

/** A [root] of a row that the tree walk has not written yet, with the toggles that show it. */
private data class Item(val root: TreeRoot, val shownBy: List<Toggle>)

/** The name of the toggle of the collection at [path] in the [scope]: `n` and a hash, so that it is a name of JavaScript. */
private fun toggleName(scope: String, path: List<Value>): String =
    "n" + (scope + JsonWriter.write(Arr(path), escapeHtml = false)).hashCode().toUInt().toString(16)

/** The keys and the values of a collection, or null if [v] is not a collection. An array has the keys 0, 1, 2 and so on. */
private fun members(v: Value): List<Pair<Value, Value>>? = when (v) {
    is Obj -> v.entries.map { (key, value) -> key to value }
    is Arr -> v.items.mapIndexed { i, item -> Num(i) to item }
    is SetV -> v.mapIndexed { i, item -> Num(i) to item }
    else -> null
}

/** The text of a [key] of an object in a row: a string as it is, and another key as its JSON text. */
private fun keyText(key: Value): String = (key as? Str)?.value ?: JsonWriter.write(key, escapeHtml = false).toString()

/** The maximum length of the preview of a value. */
private const val PREVIEW = 80

/**
 * The [value] on one line, as JSON with a space after each comma and colon. A longer text than [PREVIEW] characters
 * ends with `…`. The walk stops at that length, so a large document gives a short preview fast.
 */
private fun preview(value: Value): String {
    val text = StringBuilder()
    fun add(s: String): Boolean {
        text.append(s)
        return text.length <= PREVIEW
    }
    // Each level adds a character before it goes deeper, so the depth of the calls is at most PREVIEW.
    fun write(v: Value): Boolean {
        val members = members(v) ?: return add(JsonWriter.write(v, escapeHtml = false).toString())
        val obj = v is Obj
        return add(if (obj) "{" else "[") &&
            members.withIndex().all { (i, member) ->
                (i == 0 || add(", ")) && (!obj || add(JsonWriter.write(Str(keyText(member.first)), escapeHtml = false).toString() + ": ")) && write(member.second)
            } &&
            add(if (obj) "}" else "]")
    }
    return if (write(value)) text.toString() else text.substring(0, PREVIEW) + "…"
}

/** True if [prefix] is not null, and this path starts with it. */
private fun List<Value>.startsWith(prefix: List<Value>?): Boolean = prefix != null && prefix.size <= size && prefix == subList(0, prefix.size)
