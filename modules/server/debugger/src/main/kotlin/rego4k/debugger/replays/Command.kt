package rego4k.debugger.replays

/**
 * The step where a [Replay] pauses, from the current step. Each step is one event of the trace (see
 * [rego4k.evaluator.tracers.TraceEvent]). The steps have the numbers 1, 2, 3 and so on.
 */
enum class Command {
    /** Pause at the first step in a policy file, or at step 1 if no step is in a policy file. */
    START,

    /** Pause at the next step. */
    STEP_INTO,

    /** Pause at the next step that is not in the current node: the steps in the node run without a pause. */
    STEP_OVER,

    /** Pause at the next step outside the node that holds the current step. */
    STEP_OUT,

    /** Pause at the step before the current step. */
    STEP_BACK,

    /** Pause at the next breakpoint. */
    CONTINUE,

    /** Pause at the current step again, for example to show another tab or a new breakpoint. */
    SHOW,
}
