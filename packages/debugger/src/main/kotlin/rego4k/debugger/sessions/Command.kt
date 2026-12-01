package rego4k.debugger.sessions

/**
 * What a paused [Session] does next. Each step is one event of the trace (see [rego4k.evaluator.tracers.TraceEvent]).
 * The evaluation also pauses at a [Breakpoint], unless the command is [STOP].
 */
enum class Command {
    /** Pause at the next step. */
    STEP_INTO,

    /** Pause at the next step that is not in the current node: the steps in the node run without a pause. */
    STEP_OVER,

    /** Pause at the next step outside the node that holds the current step. */
    STEP_OUT,

    /** Pause only at a breakpoint. */
    CONTINUE,

    /** Stop the evaluation. */
    STOP,
}
