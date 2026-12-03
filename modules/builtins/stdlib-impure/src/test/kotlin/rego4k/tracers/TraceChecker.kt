package rego4k.tracers

import rego4k.errors.RegoException
import rego4k.evaluator.tracers.NodeKind
import rego4k.evaluator.tracers.Op
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.Tracer

/**
 * A tracer that examines the trace of a query while the conformance suite runs it. It writes the string form of each
 * event, and examines the depth, the locations and the bindings of each unification. At the end,
 * [checkEnd] examines the last event.
 */
class TraceChecker : Tracer {
    private var last: TraceEvent? = null

    /** True if the query gave a solution. */
    private var solved = false

    override fun trace(event: TraceEvent) {
        check(event.depth >= 0) { "negative depth: $event" }
        check(event.toString().isNotEmpty())
        event.location?.let { check(it.row >= 1 && it.col >= 1) { "a location is not in the source: $event" } }
        if (event is TraceEvent.Unify) check(event.bindings.entries.containsAll(event.bound.entries)) { "a bound var is not in the bindings: $event" }
        if (event is TraceEvent.Port && event.op == Op.EXIT && event.node == NodeKind.QUERY) solved = true
        last = event
    }

    /**
     * Examines the last event of a query that stopped with [error], or that ended with no error if [error] is null:
     * - An evaluation with an error ends with the event of the error. A compile error has no events.
     * - An evaluation with no error ends when the query has no more solutions. Then each node that started has ended,
     *   so the depth is 0 again.
     */
    fun checkEnd(error: RegoException?) {
        val last = last
        when {
            last == null -> check(error != null) { "the evaluation has no events" }
            error != null -> check(last is TraceEvent.Error && last.error === error) { "the last event is not the error: $last" }
            solved -> check(last is TraceEvent.Port && last.op != Op.ENTER && last.op != Op.EXIT) { "the last event is not the end of a search: $last" }
            else -> check(last is TraceEvent.Port && last.op == Op.FAIL && last.node == NodeKind.QUERY && last.depth == 0) {
                "the last event is not the end of the query: $last"
            }
        }
    }
}
