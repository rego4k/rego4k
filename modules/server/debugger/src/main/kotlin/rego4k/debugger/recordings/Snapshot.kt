package rego4k.debugger.recordings

import rego4k.ast.sources.Location
import rego4k.evaluator.tracers.TraceEvent
import rego4k.values.Value

/** The state of an evaluation in a debugger, at a pause or at the end. See [Recording]. */
data class Snapshot(
    val status: Status,
    /** The number of steps of the evaluation until now. */
    val steps: Int,
    /** The step where the evaluation pauses, or null at the end. */
    val event: TraceEvent?,
    /** The location of the last step that has a location, or null if no step has one yet. */
    val location: Location?,
    /** The bindings of the last step that shows bindings: a port of a node or a unification. */
    val bindings: Map<String, Value>,
    /** The last read, or null if there is none yet. */
    val read: LastRead?,
    /** The output document until now (see [OutputDocument]). */
    val output: Value,
    /** The path in [output] of the last value that the rules gave, or null if there is none yet. */
    val changed: List<Value>?,
    /** The events of the last steps of the trace, the newest last. */
    val trace: List<TraceEvent>,
    /** The results of the query, when the [status] is [Status.DONE]. */
    val results: List<Map<String, Value>>,
    /** The error, when the [status] is [Status.FAILED]. */
    val error: String?,
    /** The output of `print` until the step: at most 100 messages. */
    val printed: List<String>,
)
