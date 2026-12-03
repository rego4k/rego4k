package rego4k.debugger.recordings

/** The state of the evaluation in a [Snapshot]. */
enum class Status {
    /** A replay paused the evaluation at a step. */
    PAUSED,

    /** The evaluation ended with its results. */
    DONE,

    /** The evaluation stopped with an error. */
    FAILED,
}
