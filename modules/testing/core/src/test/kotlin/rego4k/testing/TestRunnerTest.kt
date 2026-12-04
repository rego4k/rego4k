package rego4k.testing

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.bundles.files.DataFile
import rego4k.bundles.files.DataFileName
import rego4k.evaluator.tracers.TraceEvent
import rego4k.stdlib.stdlib
import rego4k.testing.reports.GoDuration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds
import rego4k.re2.Re2Engine

/** The runner on a bundle. `ComparisonWithOpaTest` in `rego4k-cli-opa` compares the runner with `opa test`. */
class TestRunnerTest {
    private val bundle = Bundle(
        modules = mapOf(
            RegoFileName("authz_test.rego") to RegoFile(
                """
                package authz_test

                test_admin if {
                    print("roles", data.roles)
                    "admin" in data.roles
                }

                test_sums[tc.note] if {
                    some tc in [{"note": "one", "sum": 2}, {"note": "two", "sum": 4}]
                    1 + 1 == tc.sum
                }

                todo_test_later if false
                """.trimIndent(),
            ),
        ),
        dataFiles = mapOf(DataFileName("data.json") to listOf(DataFile("""{"roles": ["admin"]}"""))),
    )

    @Test
    fun `the runner gives the outcome, the print output and the test cases of each test`() {
        val results = TestRunner(Rego(Builtins.Pure.stdlib(Re2Engine))).run(bundle)
        assertEquals(listOf("test_admin", "test_sums", "todo_test_later"), results.map { it.name })
        assertEquals(listOf(Outcome.PASS, Outcome.FAIL, Outcome.SKIPPED), results.map { it.outcome })
        assertEquals("roles [\"admin\"]\n", results[0].output)
        assertEquals(listOf(TestCase("one", true, emptyList()), TestCase("two", false, emptyList())), results[1].cases)
        assertTrue(results.all { it.trace.isEmpty() })
    }

    @Test
    fun `a traced runner keeps the trace of each test, and the filter selects the tests by their full names`() {
        val results = TestRunner(Rego(Builtins.Pure.stdlib(Re2Engine)), filter = Regex("authz_test.test_admin$"), traced = true).run(bundle)
        assertEquals(listOf("data.authz_test.test_admin"), results.map { it.fullName })
        assertTrue(results[0].trace.any { it is TraceEvent.Step })
    }

    @Test
    fun `a duration has the text of Go`() {
        assertEquals(
            listOf("0s", "500ns", "1.5µs", "858.843µs", "1ms", "2.5s", "1m0.5s", "1h2m3s"),
            listOf(0.nanoseconds, 500.nanoseconds, 1500.nanoseconds, 858843.nanoseconds, 1.milliseconds, 2.5.seconds,
                60.5.seconds, 1.hours + 2.minutes + 3.seconds).map(GoDuration::text),
        )
    }
}
