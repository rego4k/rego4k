package rego4k.debugger.models

/**
 * The tabs of the sources: one for each module, and in a replay one for the query. While the page edits, [add] adds a
 * module and [remove] removes the module of the editors. Else they are null.
 */
class Tabs(val tabs: List<Tab>, val add: Action?, val remove: Action?)

/** A tab with the file [name] of its source. The [active] tab shows its source. [select] shows the source of the tab. */
class Tab(val name: String, val active: Boolean, val select: Action)

/** The source of the active tab in a replay, as code with line numbers. */
class CodeView(val lines: List<CodeLine>)

/**
 * A line [row] (1-based) of the code view. Its text is [before], then [marked], then [after]. [marked] is the source
 * text of the current step, or null if the step is not on this line.
 * - [current]: the current step is on this line.
 * - [breakpoint]: the line has a breakpoint. [toggle] sets or removes it.
 * - [skipped]: at an `Index` step, the rule index skips the rule on this line.
 */
class CodeLine(
    val row: Int,
    val before: String,
    val marked: String?,
    val after: String,
    val current: Boolean,
    val breakpoint: Boolean,
    val skipped: Boolean,
    val toggle: Action,
)
