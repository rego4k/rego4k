package rego4k.soak

/** A part of the soak run. Only one phase runs at a time, so that each phase has the whole machine. */
enum class Phase(val key: String) {
    FUZZING("fuzzing"),
    MUTATION("mutation"),
}

/**
 * The division of the [hours] of a run between the phases. The fuzzing runs first, for [FUZZ_SHARE] of the time. Then
 * PIT runs for the rest of the time. If PIT has no more batches, the fuzzing continues until the end.
 *
 * The phases do not run at the same time. A loaded machine makes PIT stop slow tests at its time limit, and makes
 * rego4k stop a case at its time-out of 5 s. Then the results show mutants as killed and differences that are false.
 */
class Schedule(hours: Double) {
    val totalSeconds = hours * 3600
    val fuzzSeconds = totalSeconds * FUZZ_SHARE

    /** The seconds of the run that are left. */
    fun remaining(fuzzed: Double, mutated: Double) = totalSeconds - fuzzed - mutated

    /** The phase to run next, or null if the time of the run is over. */
    fun next(fuzzed: Double, mutated: Double, batchesLeft: Boolean): Phase? = when {
        remaining(fuzzed, mutated) <= 0 -> null
        fuzzed < fuzzSeconds || !batchesLeft -> Phase.FUZZING
        else -> Phase.MUTATION
    }

    companion object {
        /**
         * The share of the time for fuzzing. The fuzzing finds most of its groups of differences in the first hours,
         * and a new seed mostly finds the same groups again. PIT needs more time than any run has (see the README).
         */
        const val FUZZ_SHARE = 0.25
    }
}

/** The [seconds] in hours, with two decimals, for example `1.25`. */
fun hours(seconds: Double) = "%.2f".format(seconds / 3600)
