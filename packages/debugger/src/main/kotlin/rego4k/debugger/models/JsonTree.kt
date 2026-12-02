package rego4k.debugger.models

/**
 * A JSON document as rows of text, one row for each scalar and for each start and end of a collection:
 *
 * ```text
 * {                       depth 0
 *   "roles": [            depth 1, key "roles"
 *     "dev",              depth 2
 *   ]                     depth 1
 * }                       depth 0
 * ```
 *
 * The rows are empty if there is no document.
 */
class JsonTree(val rows: List<TreeRow>)

/**
 * A row of a [JsonTree]: the [key] of a member of an object as JSON text, or null, and the [text] of the row. A row is
 * [hit] if it is in the part that the last read examined, and [changed] if it is in the last value that the rules gave.
 */
class TreeRow(val depth: Int, val key: String?, val text: String, val hit: Boolean, val changed: Boolean)
