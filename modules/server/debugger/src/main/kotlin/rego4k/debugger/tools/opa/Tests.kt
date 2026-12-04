package rego4k.debugger.tools.opa

import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.debugger.signals.Signals
import rego4k.debugger.tools.DebuggerTool
import rego4k.debugger.models.TestRow
import rego4k.debugger.models.ToolOutput
import rego4k.debugger.tools.ToolRun
import rego4k.debugger.signals.dataDocument
import rego4k.errors.RegoException
import rego4k.testing.Outcome
import rego4k.testing.TestRunner

/**
 * Runs the tests of the modules of the page, as `opa test` does: each rule whose name starts with `test_`, with the
 * data files as the data. The [runner] makes the test runner from the `Rego` of the debugger. It shows each test with
 * its outcome, and the error or the output of `print` of the test.
 */
class Tests(private val runner: (Rego) -> TestRunner = { rego -> TestRunner(rego) }) : DebuggerTool {
    override val name = "test"
    override val label = "Test"
    override val title = "Run the tests of the modules, as opa test does"

    override fun run(rego: Rego, signals: Signals): ToolRun {
        val modules = signals.files.filter { it.isModule }.associate { RegoFileName(it.name) to RegoFile(it.text) }
        val output = try {
            val results = runner(rego).run(modules, dataDocument(signals.files))
            val failed = results.count { it.outcome == Outcome.FAIL || it.outcome == Outcome.ERROR }
            val passed = results.count { it.outcome == Outcome.PASS }
            val summary = when {
                results.isEmpty() -> "The modules have no tests. A test is a rule whose name starts with test_."
                failed == 0 -> "PASS: $passed/${results.size}"
                else -> "FAIL: $failed/${results.size}"
            }
            val rows = results.map { result ->
                val message = listOfNotNull(result.error?.report, result.output.trimEnd().takeIf { it.isNotEmpty() }).joinToString("\n")
                TestRow(result.fullName, result.location?.let { "${it.file}:${it.row}" }.orEmpty(), result.outcome.name, message)
            }
            ToolOutput(label, summary, failed > 0, tests = rows)
        } catch (e: RegoException) {
            ToolOutput(label, "The modules do not compile.", failed = true, text = e.report)
        }
        return ToolRun(signals, output)
    }
}
