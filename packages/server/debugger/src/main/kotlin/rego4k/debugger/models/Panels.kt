package rego4k.debugger.models

/** The status line ([status]), red if it is an [error], and [notes], for example a change of the time zone data. */
class Messages(val status: String, val error: Boolean, val notes: List<String>)

/** The event of the current step as one line of the trace, for example `Read input.user = "alice"`. */
class StepPanel(val text: String)

/**
 * The vars of the body of the current step, with their values. The compiler makes vars of its own, for example
 * `$local3` for a term that it moves. They have no name in the source. The [bindings] have them only if [generated] is
 * true. [toggle] shows or hides them, and [hidden] is the number of the vars that do not show.
 */
class Bindings(val bindings: List<Binding>, val generated: Boolean, val hidden: Int, val toggle: Action)

/**
 * A var with its [name] in the source, and its [value] as JSON text. The [compiledName] is the name of the var after
 * the compiler, for example `x$2` for a var `x` in a nested body. A var that the compiler made has its compiled name
 * as its [name].
 */
class Binding(val name: String, val compiledName: String, val value: String)

/**
 * The input document, with the part that the last read examined. [read] tells the read, for example
 * `u["admin"] = input["users"][1]["admin"]`, or is empty if there is no read of the input.
 */
class InputPanel(val read: String, val tree: JsonTree)

/** The last lines of the trace until the current step, the newest last. At the end, the trace has all the steps. */
class Trace(val lines: List<TraceLine>)

/**
 * A line of the [Trace]: the [text] of the event of a step. The line of the [current] step is the step that the page
 * shows. [select] shows the step of the line: the replay goes back or forward to it.
 */
class TraceLine(val text: String, val current: Boolean, val select: Action)
