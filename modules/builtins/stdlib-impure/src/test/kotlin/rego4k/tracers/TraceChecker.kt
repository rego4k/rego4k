package rego4k.tracers

import rego4k.errors.RegoException
import rego4k.evaluator.tracers.Op
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.Tracer

/**
 * A tracer that examines the trace of a query while the conformance suite runs it. It writes the string form of each
 * event, and examines the depth, the locations and the queries of the events. At the end, [checkEnd] examines the
 * last event.
 */
class TraceChecker : Tracer {
    private var last: TraceEvent? = null

    /** The last event of OPA's trace: an event with an [TraceEvent.op]. */
    private var lastOfOpa: TraceEvent? = null

    /** The parent of each query that started, by the id of the query. */
    private val parents = HashMap<Int, Int>()

    override fun trace(event: TraceEvent) {
        check(event.depth >= 1) { "a depth is less than 1: $event" }
        check(event.toString().isNotEmpty())
        event.location?.let { check(it.row >= 1 && it.col >= 1) { "a location is not in the source: $event" } }
        if (event is TraceEvent.Step && event.op == Op.ENTER) {
            check(parents.put(event.queryId, event.parentId) == null) { "a query starts two times: $event" }
            check(event.queryId == 0 || event.parentId in parents) { "the parent of a query did not start: $event" }
        } else {
            check(parents[event.queryId] == event.parentId) { "an event is in a query that did not start: $event" }
        }
        last = event
        if (event.op != null) lastOfOpa = event
    }

    /**
     * Examines the last event of a query that stopped with [error], or that ended with no error if [error] is null:
     * - An evaluation with an error ends with the event of the error. A compile error has no events.
     * - An evaluation with no error ends when the search for more solutions ends: the last event of OPA's trace is not
     *   the start of a query or an expression, or a solution.
     */
    fun checkEnd(error: RegoException?) {
        val last = last
        when {
            last == null -> check(error != null) { "the evaluation has no events" }
            error != null -> check(last is TraceEvent.Error && last.error === error) { "the last event is not the error: $last" }
            else -> lastOfOpa.let { check(it != null && it.op != Op.ENTER && it.op != Op.EVAL && it.op != Op.EXIT) { "the last event is not the end of a search: $it" } }
        }
    }
}
