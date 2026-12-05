package rego4k.fuzz.targets

/** What an [Examiner] says about a case. */
sealed interface Verdict {
    /** The property holds. */
    data object Holds : Verdict

    /**
     * The case cannot show if the property holds, for example because OPA cannot run it. The report counts the cases
     * for each [reason], so that a target cannot pass because it skips its cases. A reason has no names and no values.
     */
    data class Skipped(val reason: String) : Verdict

    /** The case breaks the property. */
    interface Broken : Verdict {
        /** The kind of the fault, for example `VALUES`. The list of the known differences has it. */
        val kind: String

        /** Groups the cases that probably have the same cause. The shrinker keeps it the same. */
        val signature: String

        /** All that the property compares, as text. The list of the known differences has a digest of it. */
        val outcomes: String

        /** The case and its outcomes, as YAML for a person. A case with a policy has the format of the conformance suite. */
        val reproduction: String

        /**
         * The identity of the finding. Two findings with the same key probably have the same cause. The fuzzer reads it
         * only for a shrunk case, so it can be finer than the [signature].
         */
        val key: String get() = signature
    }
}

/**
 * The examiner gave no verdict for [case]: it threw an exception ([CRASH]), or it took more than the time limit
 * ([TIMEOUT]). The [cause] explains it. The fuzzer makes this verdict, so a target needs no code for crashes and endless loops.
 */
class Fault(override val kind: String, private val case: Case, private val cause: String) : Verdict.Broken {
    override val signature = "$kind | ${cause.lineSequence().first().take(80)}"
    override val outcomes = signature
    override val reproduction get() = cause.lines().joinToString("") { "# $it\n" } + case.text

    companion object {
        const val CRASH = "CRASH"
        const val TIMEOUT = "TIMEOUT"
    }
}
