package rego4k.debugger.models

/**
 * A JSON document as a tree that the user expands, as the variables of an IDE debugger. The [toggle] opens and closes
 * all the tree. Each row is a member of a collection, with a one-line preview of its value. The rows of the members of
 * a collection come after the row of the collection, and show only while its toggle is open:
 *
 * ```text
 * user: {"roles": ["dev", "admin"]}     depth 0, toggle n1f3a
 *   roles: ["dev", "admin"]             depth 1, toggle n9c2e, shown by n1f3a
 *     0: "dev"                          depth 2, shown by n1f3a and n9c2e
 *     1: "admin"                        depth 2, shown by n1f3a and n9c2e
 * ```
 *
 * A document that is not a collection has one row with no key. The rows are empty if there is no document.
 */
class JsonTree(val toggle: Toggle, val rows: List<TreeRow>)

/**
 * A row of a [JsonTree] at its [depth]: the [key] of a member of an object or the index of an item of an array, or
 * null, and the [text] of its value on one line, shortened with `…` if it is long. A row is [hit] if it is in the part
 * that the last read examined, and [changed] if it is in the last value that the rules gave. A row is [read] if the whole
 * query reads it: its value, its keys, its size or its type.
 *
 * A collection with members has a [toggle] that shows its members. The row shows only while each toggle of [shownBy]
 * is open: the toggles of the collections that hold it. The [title] is a note on the row, or null, for example the name
 * of a var after the compiler.
 */
class TreeRow @JvmOverloads constructor(
    val depth: Int,
    val key: String?,
    val text: String,
    val hit: Boolean,
    val changed: Boolean,
    val toggle: Toggle?,
    val shownBy: List<Toggle>,
    val title: String?,
    val read: Boolean = false,
)
