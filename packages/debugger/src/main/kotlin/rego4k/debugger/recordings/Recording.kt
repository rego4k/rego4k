package rego4k.debugger.recordings

import rego4k.evaluator.tracers.NodeKind
import rego4k.evaluator.tracers.Op
import rego4k.evaluator.tracers.TraceEvent
import rego4k.values.Value

/**
 * The state of an evaluation of a query with the [input] and the [data], from the events of its trace: the number of
 * steps, the last lines of the trace, the bindings, the last read and the output document. It makes a [Snapshot] of
 * the state. A debugger shows it.
 *
 * The output document has only the values of the rules outside a `with` modifier. A value inside a `with` modifier
 * comes from other documents, so it is not a part of the output of the query.
 */
class Recording(input: Value?, data: Value) {
    private val documents = DocumentIndex(input, data)
    private var steps = 0
    private val trace = ArrayDeque<String>()
    private var bindings = emptyMap<String, Value>()
    private var read: DocumentPath? = null
    private val output = OutputDocument()
    private var changed: List<Value>? = null

    /**
     * The depths of the `with` nodes that hold the current step, the deepest last. An event at a depth that is not more
     * than the depth of a node is outside the node.
     */
    private val withDepths = ArrayDeque<Int>()

    fun record(event: TraceEvent) {
        steps++
        trace.addLast(event.toString())
        if (trace.size > TRACE_LINES) trace.removeFirst()
        while (withDepths.isNotEmpty() && withDepths.last() >= event.depth) withDepths.removeLast()
        when (event) {
            is TraceEvent.Port -> {
                bindings = event.bindings
                if (event.node == NodeKind.WITH && (event.op == Op.ENTER || event.op == Op.REDO)) withDepths.addLast(event.depth)
            }
            is TraceEvent.Unify -> bindings = event.bindings
            is TraceEvent.Read -> documents.pathOf(event)?.let { read = it }
            is TraceEvent.RuleValue -> if (withDepths.isEmpty()) {
                output.put(event.path, event.value)
                changed = event.path
            }
            is TraceEvent.RuleMember -> if (withDepths.isEmpty()) {
                output.add(event.path, event.member)
                changed = event.path
            }
            is TraceEvent.Index, is TraceEvent.Error -> {}
        }
    }

    /** The state now, with the [status] of the evaluation, the [event] of a pause, and the [results] or the [error] at the end. */
    fun snapshot(status: Status, event: TraceEvent?, results: List<Map<String, Value>>, error: String?) =
        Snapshot(status, steps, event, bindings, read, output.value, changed, trace.toList(), results, error)
}

/** The number of lines of the trace that a [Snapshot] holds. */
private const val TRACE_LINES = 500
