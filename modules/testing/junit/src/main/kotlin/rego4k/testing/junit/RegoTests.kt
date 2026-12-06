package rego4k.testing.junit

import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Assumptions.abort
import org.junit.jupiter.api.DynamicContainer.dynamicContainer
import org.junit.jupiter.api.DynamicNode
import org.junit.jupiter.api.DynamicTest.dynamicTest
import rego4k.Rego
import rego4k.ast.sources.Location
import rego4k.bundles.Bundle
import rego4k.testing.Outcome
import rego4k.testing.TestCase
import rego4k.testing.TestResult
import rego4k.testing.TestRunner
import rego4k.testing.files.PolicyFiles
import rego4k.testing.reports.PrettyReport
import rego4k.testing.run
import java.io.File
import java.net.URI

/**
 * The Rego tests of policy files as JUnit 5 dynamic tests. A test class returns them from a `@TestFactory`:
 *
 * ```
 * @TestFactory
 * fun policies() = RegoTests.junit(Rego(Builtins.Pure.stdlib(Re2Engine)), File("policies"))
 * ```
 *
 * The runner runs all the tests when JUnit calls the factory. Then each dynamic test gives the outcome of one test:
 * - The nodes are a container for each package, with a dynamic test for each test rule, in the order of the results.
 * - A test with test cases is a container, with a dynamic test for each test case.
 * - A failure or an error fails the dynamic test. Its message is the text of `opa test -v` for that test, with the
 *   `print` output, the error, and the notes and the failures of its trace.
 * - A skipped test (`todo_test_`) aborts its dynamic test, so JUnit shows it as skipped.
 * - The source of each node is the file and the line of the rule, so that an IDE can go to the rule.
 *
 * If a module does not parse or compile, the factory throws the error.
 */
object RegoTests {
    /** The dynamic tests of the policy files at [paths], read as `opa test <path>...` reads them (see [PolicyFiles.read]). */
    fun junit(
        rego: Rego,
        vararg paths: File,
        onFailure: RegoTestFailureHandler = RegoTestFailureHandler.discovered(),
    ): List<DynamicNode> =
        junit(TestRunner(rego, traced = true), PolicyFiles.read(*paths.map(File::toPath).toTypedArray()), onFailure)

    /** The dynamic tests of the results of [runner] on [bundle]. */
    fun junit(
        runner: TestRunner,
        bundle: Bundle,
        onFailure: RegoTestFailureHandler = RegoTestFailureHandler.discovered(),
    ): List<DynamicNode> =
        runner.run(bundle).groupBy { it.pkg }.map { (pkg, results) ->
            dynamicContainer(pkg, source(results.first().location, line = false), results.map { node(it, runner.rego, bundle, onFailure) }.stream())
        }

    private fun node(result: TestResult, rego: Rego, bundle: Bundle, onFailure: RegoTestFailureHandler): DynamicNode {
        val source = source(result.location, line = true)
        if (result.cases.isNotEmpty()) {
            return dynamicContainer(result.name, source, result.cases.map { node(result, it, source, rego, bundle, onFailure) }.stream())
        }
        return dynamicTest(result.name, source) {
            when (result.outcome) {
                Outcome.PASS -> {}
                Outcome.SKIPPED -> abort<Unit>("${result.fullName} is a todo_test_")
                Outcome.FAIL, Outcome.ERROR -> {
                    onFailure.onFailure(rego, bundle, result)
                    fail<Unit>(report(result))
                }
            }
        }
    }

    /** The node of the test [case] of [result]: a container if the test case has test cases, else a dynamic test. */
    private fun node(
        result: TestResult,
        case: TestCase,
        source: URI?,
        rego: Rego,
        bundle: Bundle,
        onFailure: RegoTestFailureHandler,
    ): DynamicNode =
        if (case.cases.isNotEmpty()) {
            dynamicContainer(case.name, source, case.cases.map { node(result, it, source, rego, bundle, onFailure) }.stream())
        } else {
            dynamicTest(case.name, source) {
                if (!case.passed) {
                    onFailure.onFailure(rego, bundle, result)
                    fail<Unit>("${case.name}: FAIL\n${report(result)}")
                }
            }
        }

    /** The text of `opa test -v` for [result] alone. */
    private fun report(result: TestResult) = PrettyReport.text(listOf(result), verbose = true)

    /** The URI of the file of [location], with the line of the location if [line] is true. JUnit gives it to the IDE. */
    private fun source(location: Location?, line: Boolean): URI? = location?.let {
        val file = File(it.file).absoluteFile.toURI()
        if (line) URI("$file?line=${it.row}") else file
    }
}
