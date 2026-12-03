package rego4k.evaluator.tracers.explanations

import rego4k.evaluator.tracers.Op
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.TraceNode

/**
 * The forms of OPA's explanation of a query (`opa eval --explain` and the `explain` parameter of the REST API). Each
 * form keeps some events of the trace, as OPA's package `lineage` does. No form keeps the events of rego4k only
 * ([TraceEvent.op] is null).
 *
 * ```
 * val events = ArrayList<TraceEvent>()
 * policy.query("data.app.allow", input, tracer = events::add)
 * val lines = Explanation.FULL.lines(events)     // the lines of `opa eval --explain full --format pretty`
 * ```
 */
enum class Explanation(val text: String) {
    /** All the events of OPA's trace, but not the unifications. */
    FULL("full") {
        override fun events(trace: List<TraceEvent>) = trace.filter { it.op != null && it.op != Op.UNIFY }
    },

    /** Each [Op.NOTE] of the builtin `trace`, after the [Op.ENTER] or [Op.REDO] steps of the queries that hold it. */
    NOTES("notes") {
        override fun events(trace: List<TraceEvent>) = lineage(trace) { it.op == Op.NOTE }
    },

    /** Each [Op.FAIL], after the [Op.ENTER] or [Op.REDO] steps of the queries that hold it. */
    FAILS("fails") {
        override fun events(trace: List<TraceEvent>) = lineage(trace) { it.op == Op.FAIL }
    },

    /** All the events of OPA's trace. */
    DEBUG("debug") {
        override fun events(trace: List<TraceEvent>) = trace.filter { it.op != null }
    };

    /** The events of the [trace] that the explanation keeps. */
    abstract fun events(trace: List<TraceEvent>): List<TraceEvent>

    /**
     * The lines of the explanation of the [trace], as OPA's `PrettyTraceWithLocation` writes them: the location of each
     * event, then the event. See [PrettyTrace].
     */
    fun lines(trace: List<TraceEvent>): List<String> = PrettyTrace.lines(events(trace))
}

/**
 * The events of [trace] that [keep] selects, each after the last [Op.ENTER] or [Op.REDO] step of each query that
 * holds it, as OPA's `lineage.Filter`. A query is the query of the evaluation, a rule, the body of `not`, a
 * comprehension or the body of `every`. After each event that it keeps, the filter forgets the steps of the queries.
 * `opa test -v` uses it to show the notes and the failures of a test.
 */
fun lineage(trace: List<TraceEvent>, keep: (TraceEvent) -> Boolean): List<TraceEvent> {
    val result = ArrayList<TraceEvent>()
    var queries = HashMap<Int, TraceEvent>()
    for (event in trace) {
        if (event.op == null) continue
        if (keep(event)) {
            val path = arrayListOf(event)
            var current = queries[event.queryId]
            var previous: TraceEvent? = null
            while (current != null && current !== previous) {
                path += current
                previous = current
                current = queries[current.parentId]
            }
            result += path.asReversed()
            queries = HashMap()
        }
        if (event is TraceEvent.Step && (event.op == Op.ENTER || event.op == Op.REDO) && event.node !is TraceNode.Expression) {
            queries[event.queryId] = event
        }
    }
    return result
}
