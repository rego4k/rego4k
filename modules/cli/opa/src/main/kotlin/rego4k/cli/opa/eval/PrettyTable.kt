package rego4k.cli.opa.eval

import rego4k.encodings.JsonWriter
import rego4k.values.Bool

/**
 * The table of `opa eval --format pretty`, as OPA's `generateTableBindings` makes it with the library tablewriter:
 * - A column for each var of the first result, and for each expression whose value is not `true` or `false`. If the
 *   first result has no vars, each expression has a column. The columns of the expressions come first, in the order of
 *   the query, and then the vars, in the order of their names.
 * - A row for each result, with each value as compact JSON. A value that has more than 80 bytes ends after 80 bytes,
 *   with `...` after them.
 * - The headers are in the center of the columns, and the values are on the left. Lines of box characters surround the cells.
 */
object PrettyTable {
    private const val LIMIT = 80

    fun of(results: List<EvalResult>): String {
        val first = results.first()
        val expressions = first.expressions.indices.filter { first.bindings.isEmpty() || first.expressions[it].value !is Bool }
        val vars = first.bindings.keys.sorted()
        val header = expressions.map { first.expressions[it].text } + vars
        val rows = results.map { result ->
            (expressions.map { result.expressions[it].value } + vars.map { result.bindings.getValue(it) }).map { limited(JsonWriter.write(it).toString()) }
        }
        val widths = header.indices.map { column -> (rows.map { it[column] } + header[column]).maxOf(::width) }
        fun line(left: String, middle: String, right: String) = widths.joinToString(middle, left, right) { "─".repeat(it + 2) }
        fun row(cells: List<String>, center: Boolean) = cells.indices.joinToString("│", "│", "│") { i ->
            val space = widths[i] - width(cells[i])
            val before = if (center) space / 2 else 0
            " ".repeat(before + 1) + cells[i] + " ".repeat(space - before + 1)
        }
        return (listOf(line("┌", "┬", "┐"), row(header, center = true), line("├", "┼", "┤")) + rows.map { row(it, center = false) } + line("└", "┴", "┘"))
            .joinToString("") { "$it\n" }
    }

    /** The [text] with at most [LIMIT] bytes, and `...` after them if it had more. */
    private fun limited(text: String): String {
        val bytes = text.toByteArray()
        return if (bytes.size > LIMIT) String(bytes, 0, LIMIT) + "..." else text
    }

    /** The width of [text] on a terminal: one column for each code point. */
    private fun width(text: String) = text.codePointCount(0, text.length)
}
