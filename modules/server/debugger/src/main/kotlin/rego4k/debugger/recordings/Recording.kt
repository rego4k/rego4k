package rego4k.debugger.recordings

import rego4k.ast.sources.Location
import rego4k.builtins.contexts.PrintHook
import rego4k.evaluator.tracers.Op
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.TraceNode
import rego4k.values.Value

/**
 * The state of an evaluation of a query with the [input] and the [data], from the events of its trace: the number of
 * steps, the last lines of the trace, the last location, the bindings, the last read and the output document. It makes
 * a [Snapshot] of the state. A debugger shows it.
 *
 * The output document has only the values of the rules outside a `with` modifier. A value inside a `with` modifier
 * comes from other documents, so it is not a part of the output of the query.
 */
class Recording(input: Value?, data: Value) {
    private val documents = DocumentIndex(input, data)
    private var steps = 0
    private val trace = ArrayDeque<TraceEvent>()
    private var bindings = emptyMap<String, Value>()
    private var read: TraceEvent.Read? = null
    private val output = OutputDocument()
    private var changed: List<Value>? = null
    private var location: Location? = null

    /**
     * The depths of the expressions with `with` modifiers that hold the current step, the deepest last. An expression
     * holds the events from its [Op.EVAL] or [Op.REDO] until the next step of its query: the evaluation then continues
     * after the expression, or goes back before it.
     */
    private val withDepths = ArrayDeque<Int>()

    fun record(event: TraceEvent) {
        steps++
        event.location?.let { location = it }
        trace.addLast(event)
        if (trace.size > TRACE_LINES) trace.removeFirst()
        val leaves = event is TraceEvent.Step && event.op != Op.ENTER && event.op != Op.DUPLICATE
        while (withDepths.isNotEmpty() && (withDepths.last() > event.depth || (leaves && withDepths.last() == event.depth))) withDepths.removeLast()
        when (event) {
            is TraceEvent.Step -> {
                bindings = event.bindings
                val node = event.node
                if (node is TraceNode.Expression && node.expr.with.isNotEmpty() && (event.op == Op.EVAL || event.op == Op.REDO)) withDepths.addLast(event.depth)
            }
            is TraceEvent.Unify -> bindings = event.bindings
            is TraceEvent.Read -> read = event
            is TraceEvent.RuleValue -> if (withDepths.isEmpty()) {
                output.put(event.path, event.value)
                changed = event.path
            }
            is TraceEvent.RuleMember -> if (withDepths.isEmpty()) {
                output.add(event.path, event.member)
                changed = event.path
            }
            is TraceEvent.Index, is TraceEvent.Note, is TraceEvent.TestCase, is TraceEvent.Error -> {}
        }
    }

    /** The output of `print` until now: at most [PRINTED_LINES] messages. */
    private val printed = ArrayList<String>()

    /**
     * Gets the output of each call of `print` in the evaluation. The page shows it, and the server does not write it to
     * its log.
     */
    val printHook = PrintHook { message -> if (printed.size < PRINTED_LINES) printed += message }

    /** The state now, with the [status] of the evaluation, the [event] of a pause, and the [results] or the [error] at the end. */
    fun snapshot(status: Status, event: TraceEvent?, results: List<Map<String, Value>>, error: String?) =
        Snapshot(status, steps, event, location, bindings, read?.let(documents::examined), output.value, changed, trace.toList(), results, error, printed.toList())
}

/** The number of messages of `print` that a [Snapshot] holds. */
private const val PRINTED_LINES = 100

/** The number of lines of the trace that a [Snapshot] holds. */
private const val TRACE_LINES = 500
