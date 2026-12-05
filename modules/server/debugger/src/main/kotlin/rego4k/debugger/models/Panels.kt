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

/**
 * The output of a tool of the debugger (`rego4k.debugger.tools.DebuggerTool`): the [label] of the tool, a [summary] in one line, red if the tool [failed], and the
 * output itself:
 * - [text]: a text in a code view, for example the AST of a module. If [json], the code view colours it as JSON.
 * - [tests]: the result of each test, for the tool that runs the tests.
 */
class ToolOutput @JvmOverloads constructor(
    val label: String,
    val summary: String,
    val failed: Boolean,
    val text: String = "",
    val json: Boolean = false,
    val tests: List<TestRow> = emptyList(),
)

/**
 * The result of one test: its [name] (the package and the rule, for example `data.authz_test.test_allow`), its
 * [location] as `file:row`, its [outcome] as `opa test` writes it (`PASS`, `FAIL`, `ERROR` or `SKIPPED`), and its
 * [message]: the error of a test that has one, and the output of `print`.
 */
class TestRow(val name: String, val location: String, val outcome: String, val message: String)

/**
 * The panel of the tools below the editors: a button for each tool, and the [output] of the last tool, or null if no
 * tool ran in the last request. The [text] is the text of the output in spans, with the colours of JSON if the text is
 * JSON.
 */
class ToolsPanel(val buttons: List<ToolButton>, val output: ToolOutput?, val text: List<Span>)

/** The button of a tool: its [id] `tool-<name>`, its [label], its [title], and the [action] that runs the tool. */
class ToolButton(val id: String, val label: String, val title: String, val action: Action)
