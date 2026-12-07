package rego4k.cli.opa.test

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.bundles.errors.BundleException
import rego4k.cli.Command
import rego4k.cli.Console
import rego4k.cli.flags.CommandLine
import rego4k.cli.flags.Flag
import rego4k.cli.flags.FlagType
import rego4k.cli.flags.Flags
import rego4k.cli.flags.UsageException
import rego4k.cli.opa.sources.LoadException
import rego4k.errors.RegoException
import rego4k.testing.Outcome
import rego4k.testing.TestResult
import rego4k.testing.TestRunner
import rego4k.testing.files.PolicyFiles
import rego4k.testing.reports.PrettyReport
import rego4k.testing.run
import java.nio.file.Path
import kotlin.io.path.exists

/**
 * `opa test <path>...`: it runs the tests of the policy files of the paths with the engine [rego], prints OPA's text,
 * and gives OPA's exit code:
 * - 0: each test passed. A skipped test counts as a failure, except with `--exit-zero-on-skipped`.
 * - 1: a file did not load, a module did not parse or compile, or no test ran with `--fail-on-empty`.
 * - 2: a test failed, gave an error, or was skipped.
 *
 * With `-b`, the path is one bundle: a directory or a `.tar.gz` file. rego4k reads one bundle only.
 */
class TestCommand @JvmOverloads constructor(
    private val rego: Rego,
    private val debug: ((Rego, Bundle, List<TestResult>) -> Unit)? = null,
) : Command {
    override val name = "test"
    override val arguments = "<path> [path [...]]"
    override val flags = Flags(
        listOf(
            Flag("verbose", 'v', FlagType.Bool),
            Flag("bundle", 'b', FlagType.Bool),
            Flag("run", 'r', FlagType.Text),
            Flag("parallel", 'p', FlagType.Int),
            Flag("debug", null, FlagType.Bool, help = "open the time-travelling debugger with all failing tests after the suite finishes"),
            Flag("exit-zero-on-skipped", 'z', FlagType.Bool),
            Flag("strict-builtin-errors", null, FlagType.Bool),
            Flag("fail-on-empty", null, FlagType.Bool),
        ),
        Flags.unsupported(
            "--bench", "--benchmem", "--capabilities", "--compatible", "--count", "-c, --coverage", "--coverage-runs", "--explain",
            "-f, --format", "--ignore", "-m, --max-errors", "-s, --schema", "--sort", "-t, --target", "--threshold",
            "--timeout", "--v0-compatible", "--var-values", "-w, --watch",
        ),
    )

    override fun run(line: CommandLine, console: Console): Int {
        val paths = line.arguments.map(Path::of)
        if (paths.isEmpty()) throw UsageException("specify at least one file")
        val bundle = line.bool("bundle")
        if (bundle && paths.size > 1) throw UsageException("not supported by rego4k: --bundle with more than one path")
        paths.firstOrNull { !it.exists() }?.let { missing ->
            val error = LoadException.Missing(missing.toString(), bundle)
            console.err.println(if (bundle) "unable to load bundle $missing: ${error.text}" else error.text)
            return 1
        }
        val debugFlag = line.bool("debug")
        if (debugFlag && debug == null) throw UsageException("not supported by rego4k: --debug")
        val verbose = line.bool("verbose")
        val parallel = line.int("parallel")?.takeIf { it > 0 } ?: Runtime.getRuntime().availableProcessors()
        val (loaded, results) = try {
            val runner = TestRunner(rego, line.text("run")?.let(::Regex), line.bool("strict-builtin-errors"), traced = verbose || debugFlag, parallel = parallel)
            val loaded = if (bundle) PolicyFiles.bundle(paths.single()) else PolicyFiles.read(*paths.toTypedArray())
            loaded to runner.run(loaded)
        } catch (e: RegoException) {
            console.err.println(if (e.code == RegoException.PARSE) e.report.replaceFirst(" occurred", " occurred during loading") else e.report)
            return 1
        } catch (e: BundleException) {
            console.err.println(if (bundle) paths.single().let { "unable to load bundle $it: bundle $it: ${e.message}" } else e.message)
            return 1
        }
        console.out.print(PrettyReport.text(results, verbose))
        if (debugFlag && debug != null && results.any { it.outcome == Outcome.FAIL || it.outcome == Outcome.ERROR }) {
            debug(rego, loaded, results)
        }
        if (results.isEmpty() && line.bool("fail-on-empty")) {
            console.err.println("no tests were run")
            return 1
        }
        return exitCode(results, line.bool("exit-zero-on-skipped"))
    }

    /** OPA's exit code for [results]: 2 if a test did not pass, and else 0. With [exitZeroOnSkipped], a skipped test passes. */
    private fun exitCode(results: List<TestResult>, exitZeroOnSkipped: Boolean): Int =
        if (results.any { it.outcome != Outcome.PASS && !(it.outcome == Outcome.SKIPPED && exitZeroOnSkipped) }) 2 else 0
}
