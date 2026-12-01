package rego4k.debugger.recordings

/** The state of the evaluation in a [Snapshot]. */
enum class Status {
    /** The evaluation waits for the next [Command]. */
    PAUSED,

    /** The evaluation ended with its results. */
    DONE,

    /** The evaluation stopped with an error. */
    FAILED,

    /** The debugger stopped the evaluation. */
    STOPPED,
}
