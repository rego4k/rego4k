package rego4k.debugger.server

import rego4k.evaluator.tracers.Op
import rego4k.evaluator.tracers.TraceEvent
import rego4k.testing.TestCase
import rego4k.testing.TestResult

/**
 * One failed or errored Rego test rule shown in a [DebugSession].
 *
 * [reason] is a one-line hint of why the rule failed: the error message, the failing test case names, or the last
 * failing expression and its location. [output] holds the trimmed `print` output of the test, if any.
 */
data class FailedTest @JvmOverloads constructor(
    val fullName: String,
    val pkg: String,
    val name: String,
    val outcome: String,
    val file: String?,
    val row: Int?,
    val reason: String,
    val output: String = "",
) {
    /** The source location as `file:row`, or `file`, or empty if unknown. */
    val location: String
        get() = when {
            file != null && row != null -> "$file:$row"
            file != null -> file
            else -> ""
        }

    /** True if [query] matches the name, package, location or failure reason of this test, ignoring case. */
    fun matches(query: String): Boolean {
        val needle = query.trim()
        if (needle.isEmpty()) return true
        return fullName.contains(needle, ignoreCase = true) ||
            location.contains(needle, ignoreCase = true) ||
            reason.contains(needle, ignoreCase = true)
    }

    companion object {
        /** Creates a [FailedTest] for a single query with no [TestResult], as in [DebugSession.start]. */
        @JvmStatic
        @JvmOverloads
        fun forQuery(title: String, query: String, file: String? = null): FailedTest = FailedTest(
            fullName = query,
            pkg = query.substringBeforeLast('.', ""),
            name = if (title == query) query.substringAfterLast('.') else title,
            outcome = "FAIL",
            file = file,
            row = null,
            reason = "",
        )

        /** Builds a [FailedTest] from a [TestResult], extracting a one-line failure hint from its error, cases or trace. */
        @JvmStatic
        fun from(result: TestResult): FailedTest = FailedTest(
            fullName = result.fullName,
            pkg = result.pkg,
            name = result.name,
            outcome = result.outcome.name,
            file = result.location?.file,
            row = result.location?.row,
            reason = reasonOf(result),
            output = result.output.trim(),
        )

        private fun reasonOf(result: TestResult): String {
            result.error?.let { error ->
                return error.report.lineSequence().firstOrNull { it.isNotBlank() }?.trim() ?: error.fullMessage
            }
            if (result.cases.isNotEmpty()) {
                val all = leafCases(result.cases)
                val failed = all.filter { !it.passed }.map { it.name }
                if (failed.isNotEmpty()) {
                    val shown = failed.take(3).joinToString(", ")
                    val more = if (failed.size > 3) " (+${failed.size - 3} more)" else ""
                    return "${failed.size}/${all.size} cases failed: $shown$more"
                }
            }
            val event = result.trace.lastOrNull { it is TraceEvent.Error && !it.location?.file.isNullOrEmpty() }
                ?: result.trace.lastOrNull { it is TraceEvent.Step && it.op == Op.FAIL && !it.location?.file.isNullOrEmpty() }
            if (event != null) {
                val loc = event.location
                val text = event.toString().replace(Regex("^(\\| )+"), "").removePrefix("Fail ").removePrefix("Error ").trim()
                return if (loc != null && loc.file.isNotEmpty()) "${loc.file}:${loc.row}: $text" else text
            }
            return "Evaluated to false or undefined"
        }

        private fun leafCases(cases: List<TestCase>): List<TestCase> =
            cases.flatMap { if (it.cases.isEmpty()) listOf(it) else leafCases(it.cases) }
    }
}

/** Counts of all tests in a suite shown in the top bar of a [DebugSession]. */
data class SuiteSummary(val failed: Int, val passed: Int, val skipped: Int) {
    /** The total number of tests in the suite. */
    val total: Int get() = failed + passed + skipped
}

/** How the user ended a [DebugSession]. */
enum class SessionDecision {
    /** Resume normal test execution (next failing test, or finish the suite). */
    CONTINUE,

    /** Stop pausing on individual failures, run the rest of the suite, and open all failed rules together. */
    WAIT_FOR_SUITE,
}
