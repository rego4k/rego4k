package rego4k.evaluator.tracers

/**
 * Receives each step of an evaluation, in the order of the steps. Give a tracer to
 * [rego4k.Rego.Policy.Prepared.eval] or [rego4k.Rego.Policy.query]. Without a tracer, the evaluator makes no events.
 *
 * The evaluator calls [trace] on the thread of the evaluation, and waits until it returns. Thus a debugger can pause the
 * evaluation in [trace]. Each event is a copy of the state of its step, so it stays correct after [trace] returns.
 *
 * A tracer does not change the evaluation. If [trace] throws an exception, the evaluation stops with that exception.
 *
 * ```
 * val events = ArrayList<TraceEvent>()
 * policy.query("data.app.allow", input, tracer = events::add)
 * ```
 */
fun interface Tracer {
    fun trace(event: TraceEvent)
}
