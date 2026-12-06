package rego4k.testing.junit

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicContainer
import org.junit.jupiter.api.DynamicNode
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import org.opentest4j.AssertionFailedError
import org.opentest4j.TestAbortedException
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.stdlib.stdlib
import rego4k.testing.TestResult
import java.io.File
import rego4k.re2.Re2Engine

class RegoTestsTest {
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine))

    /** The Rego tests of `policies/passing`, as a user runs them. JUnit shows `todo_test_vouchers` as skipped. */
    @TestFactory
    fun passing() = RegoTests.junit(rego, File("$DIR/passing"))

    @Test
    fun `a failure fails its dynamic test with the text of opa test, and a todo test aborts`() {
        val tests = tests(RegoTests.junit(rego, File("$DIR/failing"), onFailure = RegoTestFailureHandler.NONE))
        val outcomes = tests.associate { (path, test) ->
            path to try {
                test.executable.execute()
                "PASS"
            } catch (e: AssertionFailedError) {
                e.message!!.lines().first()
            } catch (_: TestAbortedException) {
                "SKIPPED"
            }
        }
        assertEquals(
            mapOf(
                "data.failing_test/test_fails" to "$DIR/failing/failing_test.rego:3:",
                "data.failing_test/test_error" to "$DIR/failing/failing_test.rego:8:",
                "data.failing_test/test_cases/one" to "PASS",
                "data.failing_test/test_cases/two" to "two: FAIL",
                "data.failing_test/todo_test_later" to "SKIPPED",
            ),
            outcomes,
        )
        val source = tests.first().second.testSourceUri.get()
        assertEquals(File("$DIR/failing/failing_test.rego").absoluteFile.toURI().toString() + "?line=3", source.toString())
    }

    @Test
    fun `the message of a failure has the print output and the trace`() {
        val test = tests(RegoTests.junit(rego, File("$DIR/failing"))).first().second
        val message = try {
            test.executable.execute()
            ""
        } catch (e: AssertionFailedError) {
            e.message!!
        }
        assertTrue(message.contains("  checked\n")) { message }
        assertTrue(message.contains("| | Fail 1 = 2")) { message }
    }

    @Test
    fun `onSuiteFinished runs once after all dynamic tests finish`() {
        val suiteResults = ArrayList<List<TestResult>>()
        val handler = object : RegoTestFailureHandler {
            override fun onFailure(rego: Rego, bundle: Bundle, result: TestResult) {}
            override fun onSuiteFinished(rego: Rego, bundle: Bundle, results: List<TestResult>) {
                suiteResults += results
            }
        }
        val tests = tests(RegoTests.junit(rego, File("$DIR/failing"), onFailure = handler))
        tests.forEach { (_, test) ->
            try {
                test.executable.execute()
            } catch (_: AssertionFailedError) {
            } catch (_: TestAbortedException) {
            }
        }
        assertEquals(1, suiteResults.size)
        assertEquals(4, suiteResults.single().size)
    }

    /** Each dynamic test below [nodes], with the names of its path. A container gives its children one time. */
    private fun tests(nodes: List<DynamicNode>, path: String = ""): List<Pair<String, DynamicTest>> = nodes.flatMap { node ->
        val name = if (path.isEmpty()) node.displayName else "$path/${node.displayName}"
        when (node) {
            is DynamicContainer -> tests(node.children.toList(), name)
            is DynamicTest -> listOf(name to node)
            else -> emptyList()
        }
    }

    private companion object {
        const val DIR = "src/test/kotlin/rego4k/testing/junit/policies"
    }
}
