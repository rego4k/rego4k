package rego4k.testing.reports

import rego4k.errors.RegoException
import rego4k.evaluator.tracers.Op
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.explanations.PrettyTrace
import rego4k.evaluator.tracers.explanations.lineage
import rego4k.testing.Outcome
import rego4k.testing.TestCase
import rego4k.testing.TestResult

/**
 * The text of the results of tests, as the default output of `opa test` gives it (OPA's `tester.PrettyReporter`).
 *
 * ```text
 * policies/authz_test.rego:9:
 * data.authz_test.test_bob_denied: FAIL (59.751µs)
 * --------------------------------------------------------------------------------
 * PASS: 4/5
 * FAIL: 1/5
 * ```
 *
 * Without `verbose`, the text shows each test that did not pass, its `print` output and its error. With `verbose`
 * (`opa test -v`), it shows each test, and then the trace of each failed test: its notes and its failures. The trace
 * needs a `traced` runner.
 *
 * The text copies a quirk of OPA: its writer of indented text indents at the start of each write, also before the
 * end of a line. Thus each line of a trace has two spaces after its location column and two spaces at its end.
 */
object PrettyReport {
    @JvmStatic
    @JvmOverloads
    fun text(results: List<TestResult>, verbose: Boolean = false): String {
        val out = Output()
        var dirty = false
        var pass = 0
        var fail = 0
        var skip = 0
        var errors = 0
        var lastFile = ""
        val failures = ArrayList<TestResult>()
        for (result in results) {
            when (result.outcome) {
                Outcome.SKIPPED -> skip++
                Outcome.ERROR -> errors++
                Outcome.PASS, Outcome.FAIL -> {
                    if (result.outcome == Outcome.FAIL) failures += result
                    val leaves = cases(result.cases).map { it.second }.filter { it.cases.isEmpty() }
                    if (result.cases.isEmpty()) {
                        if (result.outcome == Outcome.PASS) pass++ else fail++
                    } else leaves.forEach { if (it.passed) pass++ else fail++ }
                }
            }
            if (verbose || result.outcome != Outcome.PASS) {
                result.location?.let {
                    if (lastFile != "" && lastFile != it.file) out.line()
                    out.line("${it.file}:${it.row}:")
                    lastFile = it.file
                }
                dirty = true
                out.line(header(result))
                for ((names, case) in cases(result.cases)) {
                    if (!case.passed || verbose) out.write("  ".repeat(names.size - 1) + "${case.name}: ${outcome(case)}\n", 2)
                }
                if (result.output.isNotEmpty()) {
                    out.line()
                    out.write(result.output.trim() + "\n", 2)
                    out.line()
                }
            }
            result.error?.let { out.line("  ${errorText(it)}") }
        }
        if (fail > 0 && verbose) {
            out.rule()
            out.line("FAILURES")
            out.rule()
            for (failure in failures) {
                out.line(header(failure))
                trace(out, failure.trace)
                if (failure.cases.isNotEmpty()) {
                    out.line()
                    for ((names, case) in cases(failure.cases)) {
                        if (case.passed || case.cases.isNotEmpty()) continue
                        names.forEachIndexed { i, name -> out.write("$name: ${outcome(case)}\n", 2 + 2 * i) }
                    }
                }
                out.line()
            }
        }
        if (dirty) out.rule()
        val total = pass + fail + skip + errors
        if (pass != 0) out.line("PASS: $pass/$total")
        if (fail != 0) out.line("FAIL: $fail/$total")
        if (skip != 0) out.line("SKIPPED: $skip/$total")
        if (errors != 0) out.line("ERROR: $errors/$total")
        return out.text.toString()
    }

    /** The first line of a result, for example `data.authz_test.test_allow: PASS (1.2ms)`. A skipped test has no time. */
    fun header(result: TestResult): String =
        "${result.fullName}: ${result.outcome}" + if (result.outcome == Outcome.SKIPPED) "" else " (${GoDuration.text(result.duration)})"

    /**
     * The text of an error, as OPA prints it: a compile error (code `rego_...`) as Go's `ast.Errors`, for example `1 error
     * occurred: 1:1: rego_type_error: ...`, and an error of the evaluation as `<location>: <code>: <message>`.
     */
    fun errorText(error: RegoException): String = if (error.code.startsWith("rego_")) error.report else error.fullMessage

    /** The lines of the trace of a failure: its notes and its failures, as `opa test -v` shows them. */
    fun traceLines(trace: List<TraceEvent>): List<Pair<String, String>> =
        PrettyTrace.rows(lineage(trace) { it.op == Op.NOTE || it.op == Op.FAIL })

    /** An empty line, then the lines of the [trace], each with OPA's indents (see [PrettyReport]). */
    private fun trace(out: Output, trace: List<TraceEvent>) {
        out.line()
        for ((location, text) in traceLines(trace)) {
            out.write("$location ", 2)
            out.write(text, 2)
            out.write("\n", 2)
        }
    }

    private fun outcome(case: TestCase) = if (case.passed) "PASS" else "FAIL"

    /** Each test case of [cases] and each test case below it, depth first, with the names of its path. */
    @JvmOverloads fun cases(cases: List<TestCase>, path: List<String> = emptyList()): List<Pair<List<String>, TestCase>> =
        cases.flatMap { case -> listOf(path + case.name to case) + cases(case.cases, path + case.name) }

    /** The text of a report. [write] copies OPA's `indentingWriter`: it indents at the start of each write, and after each end of a line in the text but its last. */
    private class Output {
        val text = StringBuilder()

        fun line(line: String = "") {
            text.append(line).append('\n')
        }

        fun write(s: String, indent: Int) {
            var start = true
            for (c in s) {
                if (start) text.append(" ".repeat(indent))
                text.append(c)
                start = c == '\n'
            }
        }

        fun rule() = line("-".repeat(80))
    }
}
