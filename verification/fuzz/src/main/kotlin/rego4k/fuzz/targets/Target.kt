package rego4k.fuzz.targets

/**
 * A property of rego4k that must hold for each case, for example "rego4k gives the result of OPA" or "a change to
 * unreachable code does not change the shaken bundle". The fuzzer makes the cases of a target from a seed, examines
 * them on many threads, and makes each case that breaks the property smaller.
 *
 * A new target is one class and one line in [rego4k.fuzz.targets] (see "Add a target" in `verification/fuzz/README.md`).
 * It gets the gate, the nightly run, the soak run, the findings and the reports from the fuzzer.
 */
interface Target<C : Case> {
    /** The name of the target, for example `shaking/unreachable`. The targets of one part of rego4k have the same first part. */
    val name: String

    /** The packages of rego4k that the target examines, for example `rego4k.bundles.shaking`. */
    val code: List<String>

    /** The number of indexes that the fuzz gate examines. With 0, only the longer runs examine the target. */
    val gateCount: Int

    /** True if the cases depend on the seed. If not, a soak run examines the target only one time. */
    val seeded: Boolean get() = true

    /**
     * The cases at the [index] of the [seed]. The same [seed] and [index] always give the same cases, so that one
     * command runs a case again. After the last case of a fixed set, the list is empty.
     */
    fun cases(seed: Long, index: Int): List<C>

    /** Makes the examiner of one thread. It can hold resources, for example a server of OPA. */
    fun examiner(): Examiner<C>

    /** The forms of [case] with one part removed. The shrinker takes the first form that breaks the property in the same way. */
    fun smaller(case: C): Sequence<C> = emptySequence()
}

/** An input of a [Target]. */
interface Case {
    /** The name identifies the case in a run, for example `g1-42/reversed`: seed 1, index 42. */
    val name: String

    /** The length of the case. The fuzzer shrinks the smallest cases of a fault. */
    val size: Int

    /** The case as YAML for a person. */
    val text: String
}

/** Examines the cases of a [Target] on one thread. The fuzzer closes it when the thread has no more cases. */
fun interface Examiner<in C : Case> : AutoCloseable {
    fun examine(case: C): Verdict

    override fun close() {}
}
