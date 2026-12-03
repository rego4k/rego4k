package rego4k.evaluator.tracers.explanations

import rego4k.optins.Rego4kVolatile
import rego4k.ast.sources.Location
import rego4k.evaluator.tracers.TraceEvent

/**
 * OPA's text form of a trace with locations (`topdown.PrettyTraceWithLocation`). It is a table with two columns: the
 * location of each event, and the event. The location column is as wide as its longest location, and 4 spaces more.
 *
 * ```
 * query:1           Enter data.app.allow = _
 * query:1           | Eval data.app.allow = _
 * policy.rego:3     | Enter data.app.allow
 * ```
 *
 * The depth of each query is the depth of its parent and 1 more, from the first event of the query in the [events].
 * Thus a filtered trace can give a query a smaller depth than the evaluation, as in OPA.
 */
@Rego4kVolatile object PrettyTrace {
    /** The lines of the table of the [events]. */
    fun lines(events: List<TraceEvent>): List<String> = rows(events).map { (location, text) -> "$location $text" }

    /**
     * The cells of each row of the table of the [events]: the location, with spaces to the width of its column, and the
     * event. `opa test` writes each cell in a separate write, so it needs the cells (see `rego4k-testing-core`).
     */
    fun rows(events: List<TraceEvent>): List<Pair<String, String>> {
        val depths = HashMap<Int, Int>()
        val files = FilePaths.aliases(events.mapNotNull { it.location })
        val rows = events.map { event ->
            val depth = depths[event.queryId] ?: ((depths[event.parentId] ?: 0) + 1).also { depths[event.queryId] = it }
            location(event.location, files) to event.text(depth)
        }
        val width = (rows.maxOfOrNull { it.first.length } ?: 0) + COLUMN_PADDING
        return rows.map { (location, text) -> location.padEnd(width) to text }
    }

    /** The text of [location]: `query:<row>` in a query, or else the alias of the file and the row. */
    private fun location(location: Location?, files: Map<String, String>): String = when {
        location == null -> ""
        location.file.isEmpty() -> "query:${location.row}"
        else -> "${files[location.file]}:${location.row}"
    }

    /** The spaces after the longest location, as OPA's `columnPadding`. */
    private const val COLUMN_PADDING = 4
}
