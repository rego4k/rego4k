package rego4k.debugger.models

/** The status line ([status]), red if it is an [error], and [notes], for example a change of the time zone data. */
class Messages(val status: String, val error: Boolean, val notes: List<String>)

/** The event of the current step as one line of the trace, for example `Read input.user = "alice"`. */
class StepPanel(val text: String)

/** The vars of the body of the current step, with their values as JSON text. */
class Bindings(val bindings: List<Binding>)

class Binding(val name: String, val value: String)

/**
 * The input document, with the part that the last read examined. [read] tells the read, for example
 * `u["admin"] = input["users"][1]["admin"]`, or is empty if there is no read of the input.
 */
class InputPanel(val read: String, val tree: JsonTree)

/** The last lines of the trace until the current step, the newest last. At the end, the trace has all the steps. */
class Trace(val lines: List<TraceLine>)

/**
 * A line of the [Trace]: the [text] of the event of the [step]. The line of the [current] step is the step that the
 * page shows. [select] shows the step of the line: the replay goes back or forward to it.
 */
class TraceLine(val text: String, val step: Int, val current: Boolean, val select: Action)
