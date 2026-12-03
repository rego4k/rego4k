package rego4k.testing.commandline

import rego4k.Rego
import rego4k.bundles.errors.BundleException
import rego4k.errors.RegoException
import rego4k.testing.Outcome
import rego4k.testing.TestResult
import rego4k.testing.TestRunner
import rego4k.testing.files.PolicyFiles
import rego4k.testing.reports.PrettyReport
import rego4k.testing.run
import java.io.PrintStream

/**
 * `opa test` with rego4k: it runs the tests of the policy files of [TestOptions.paths] with the engine [rego], prints
 * OPA's text to [out] and the errors to [err], and gives OPA's exit code:
 * - 0: each test passed. A skipped test counts as a failure, except with `--exit-zero-on-skipped`.
 * - 1: a file did not load, a module did not parse or compile, or no test ran with `--fail-on-empty`.
 * - 2: a test failed, gave an error, or was skipped.
 */
class TestCommand(private val rego: Rego) {
    fun run(options: TestOptions, out: PrintStream, err: PrintStream): Int {
        val results = try {
            val runner = TestRunner(rego, options.run, options.strictBuiltinErrors, traced = options.verbose)
            runner.run(if (options.bundle) PolicyFiles.bundle(options.paths.single()) else PolicyFiles.read(*options.paths.toTypedArray()))
        } catch (e: RegoException) {
            err.println(if (e.code == RegoException.PARSE) e.report.replaceFirst(" occurred", " occurred during loading") else e.report)
            return 1
        } catch (e: BundleException) {
            err.println(if (options.bundle) options.paths.single().let { "unable to load bundle $it: bundle $it: ${e.message}" } else e.message)
            return 1
        }
        out.print(PrettyReport.text(results, options.verbose))
        if (results.isEmpty() && options.failOnEmpty) {
            err.println("no tests were run")
            return 1
        }
        return exitCode(results, options.exitZeroOnSkipped)
    }

    companion object {
        /** OPA's exit code for [results]: 2 if a test did not pass, and else 0. With [exitZeroOnSkipped], a skipped test passes. */
        fun exitCode(results: List<TestResult>, exitZeroOnSkipped: Boolean): Int =
            if (results.any { it.outcome != Outcome.PASS && !(it.outcome == Outcome.SKIPPED && exitZeroOnSkipped) }) 2 else 0
    }
}
