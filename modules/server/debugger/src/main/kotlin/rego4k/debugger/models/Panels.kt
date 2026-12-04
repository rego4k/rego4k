package rego4k.debugger.models

/** The status line ([status]), red if it is an [error], and [notes], for example a change of the time zone data. */
class Messages(val status: String, val error: Boolean, val notes: List<String>)

/** The event of the current step as one line of the trace, for example `Read input.user = "alice"`. */
class StepPanel(val text: String)

/**
 * The vars of the body of the current step, with their values, as a [tree]: one row for each var at depth 0, with its
 * name in the source as its key. If the compiler renamed the var, for example `x` to `x$2` in a nested body, the row
 * has the compiled name in its title. The compiler makes vars of its own, for example `$local3` for a term that it
 * moves. They have no name in the source. The [tree] has them only if [generated] is true. [toggle] shows or hides
 * them, and [hidden] is the number of the vars that do not show.
 */
class Bindings(val tree: JsonTree, val generated: Boolean, val hidden: Int, val toggle: Action)

/**
 * The input document, with the part that the last read examined. [read] tells the read, for example
 * `u["admin"] = input["users"][1]["admin"]`, or is empty if there is no read of the input.
 */
class InputPanel(val read: String, val tree: JsonTree)

/** The last lines of the trace until the current step, the newest last. At the end, the trace has all the steps. */
class Trace(val lines: List<TraceLine>)

/**
 * A line of the [Trace]: the event of the [step], as a frame of a call stack. The [operation] is the operation of the
 * event, for example `Enter`, `Eval`, `Unify`, `Read` or `Exit`, and the [text] is the rest of the event, for example
 * the expression. The [depth] is the number of queries that hold the event. The [location] is `file:row`, with `query`
 * as the file of the query, or empty if the event has no location. The line of the [current] step is the step that the
 * page shows. [select] shows the step of the line: the replay goes back or forward to it.
 */
class TraceLine(
    val step: Int,
    val operation: String,
    val text: String,
    val depth: Int,
    val location: String,
    val current: Boolean,
    val select: Action,
)

/** The breakpoints, in the order of their files and rows. */
class Breakpoints(val breakpoints: List<BreakpointRow>)

/**
 * A breakpoint on the line [row] of the [file], with `query` as the file of the query. [focus] shows the file in the
 * code view, or is null if the page has no such file. [remove] removes the breakpoint.
 */
class BreakpointRow(val file: String, val row: Int, val focus: Action?, val remove: Action)

/**
 * The toggles of the layout: the [explorer] panel on the left, its tab [bundles] (the tab of the files while it is
 * closed), and the sections [variables], [callStack] and [breakpoints] of a replay.
 */
class LayoutToggles(val explorer: Toggle, val bundles: Toggle, val variables: Toggle, val callStack: Toggle, val breakpoints: Toggle)
