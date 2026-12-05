package rego4k.testing

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.builtins.contexts.BuiltinContext
import rego4k.builtins.str
import rego4k.bundles.Bundle
import rego4k.bundles.files.DataFile
import rego4k.bundles.files.DataFileName
import rego4k.compiler.compiled.CompiledPolicy
import rego4k.compiler.compiled.CompiledQuery
import rego4k.evaluator.Evaluator
import rego4k.evaluator.QueryResult
import rego4k.evaluator.rules.RuleIndexes
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.Tracer
import rego4k.stdlib.stdlib
import rego4k.testing.reports.GoDuration
import rego4k.types.Type
import rego4k.values.Bool
import rego4k.values.Value
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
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

    @Test
    fun `tests run in parallel and keep the order of their files and rules`() {
        val secondStarted = CountDownLatch(1)
        val sync = Builtin.Impure("test.sync", Type.anyFunction(1)) { args ->
            when (args.str(0)) {
                "first" -> Bool(secondStarted.await(5, TimeUnit.SECONDS))
                "second" -> {
                    secondStarted.countDown()
                    Bool.TRUE
                }
                else -> Bool.FALSE
            }
        }
        val modules = mapOf(
            RegoFileName("a_test.rego") to RegoFile(
                """
                package a_test
                test_first if { print("first"); test.sync("first") }
                todo_test_mid if false
                """.trimIndent(),
            ),
            RegoFileName("b_test.rego") to RegoFile(
                """
                package b_test
                test_second if { print("second"); test.sync("second") }
                """.trimIndent(),
            ),
        )
        val results = TestRunner(Rego(Builtins.Pure.stdlib(Re2Engine) + sync), traced = true, parallel = 2).run(modules)
        assertEquals(listOf("test_first", "todo_test_mid", "test_second"), results.map { it.name })
        assertEquals(listOf(Outcome.PASS, Outcome.SKIPPED, Outcome.PASS), results.map { it.outcome })
        assertEquals(listOf("first\n", "", "second\n"), results.map { it.output })
        assertTrue(results[0].trace.any { it is TraceEvent.Step })
        assertTrue(results[1].trace.isEmpty())
        assertTrue(results[2].trace.any { it is TraceEvent.Step })
    }

    @Test
    fun `parallel limits the number of tests that run at the same time`() {
        val active = AtomicInteger()
        val maxActive = AtomicInteger()
        val barrier = CyclicBarrier(2)
        val track = Builtin.Impure("test.track", Type.anyFunction(0)) {
            val now = active.incrementAndGet()
            maxActive.accumulateAndGet(now, ::maxOf)
            try {
                barrier.await(5, TimeUnit.SECONDS)
                Bool.TRUE
            } finally {
                active.decrementAndGet()
            }
        }
        val modules = mapOf(
            RegoFileName("parallel_test.rego") to RegoFile(
                """
                package parallel_test
                test_1 if test.track()
                test_2 if test.track()
                test_3 if test.track()
                test_4 if test.track()
                """.trimIndent(),
            ),
        )
        val results = TestRunner(Rego(Builtins.Pure.stdlib(Re2Engine) + track), parallel = 2).run(modules)
        assertEquals(listOf("test_1", "test_2", "test_3", "test_4"), results.map { it.name })
        assertTrue(results.all { it.outcome == Outcome.PASS })
        assertEquals(2, maxActive.get())
    }

    @Test
    fun `parallel 1 runs the tests one after the other on the current thread`() {
        val threads = CopyOnWriteArrayList<Thread>()
        val record = Builtin.Impure("test.thread", Type.anyFunction(0)) {
            threads += Thread.currentThread()
            Bool.TRUE
        }
        val modules = mapOf(
            RegoFileName("serial_test.rego") to RegoFile(
                """
                package serial_test
                test_1 if test.thread()
                test_2 if test.thread()
                """.trimIndent(),
            ),
        )
        val results = TestRunner(Rego(Builtins.Pure.stdlib(Re2Engine) + record), parallel = 1).run(modules)
        assertTrue(results.all { it.outcome == Outcome.PASS })
        assertEquals(listOf(Thread.currentThread(), Thread.currentThread()), threads)
    }

    @Test
    fun `parallel must be at least 1`() {
        val rego = Rego(Builtins.Pure.stdlib(Re2Engine))
        assertThrows(IllegalArgumentException::class.java) { TestRunner(rego, parallel = 0) }
        assertThrows(IllegalArgumentException::class.java) { TestRunner(rego, parallel = -1) }
    }

    @Test
    fun `an unexpected exception from the evaluator propagates directly`() {
        val failing = object : Evaluator {
            override fun query(policy: CompiledPolicy, ruleIndexes: RuleIndexes, query: CompiledQuery, input: Value?, data: Value, context: BuiltinContext, strict: Boolean, tracer: Tracer?): QueryResult =
                throw IllegalStateException("boom")
        }
        val modules = mapOf(
            RegoFileName("boom_test.rego") to RegoFile(
                """
                package boom_test
                test_1 if true
                test_2 if true
                """.trimIndent(),
            ),
        )
        val error = assertThrows(IllegalStateException::class.java) {
            TestRunner(Rego(Builtins.Pure.stdlib(Re2Engine), evaluator = failing), parallel = 2).run(modules)
        }
        assertEquals("boom", error.message)
    }
}
