package rego4k.largeinputs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.stdlib.stdlib
import rego4k.values.*

/**
 * A long rule body and a long query must not use the stack in proportion to their length, and the time of their
 * compile and evaluation must grow linearly with the length. Each case has [N] expressions. It runs on a small stack
 * (see [onSmallStack]), and must end in [LIMIT_MS]. OPA 1.23.0 gives the same results.
 *
 * Before the fix, a body of 500 expressions gave a `StackOverflowError`, and the compile of a body of 2000 expressions
 * did not end in 60 s. If the compile or the evaluation becomes quadratic again, a case takes more than [LIMIT_MS].
 */
class LongInputsTest {
    private val rego = Rego(Builtins.stdlib)

    /** A case: the module (or none), the query and the expected value of `x`. */
    class Case(val name: String, val module: String?, val query: String, val expected: Value) {
        override fun toString() = name
    }

    @ParameterizedTest
    @MethodSource("cases")
    fun `a long input does not overflow the stack and takes linear time`(case: Case) {
        val modules = case.module?.let { mapOf(RegoFileName("p.rego") to RegoFile(it)) } ?: emptyMap()
        val start = System.nanoTime()
        val result = onSmallStack(case.name) { rego.compile(modules).query(case.query).single()["x"] }
        val ms = (System.nanoTime() - start) / 1_000_000
        assertEquals(case.expected, result)
        assertTrue(ms < LIMIT_MS) { "${case.name} took $ms ms. The limit is $LIMIT_MS ms. Look for a step that is not linear in the length." }
    }

    companion object {
        private const val N = 10_000
        private const val LIMIT_MS = 5_000

        /** `x0 := 0`, `x1 := x0 + 1`, ..., `x9999 := x9998 + 1`: each expression uses the expression before it. */
        private val steps = listOf("x0 := 0") + (1 until N).map { "x$it := x${it - 1} + 1" }

        @JvmStatic
        fun cases() = listOf(
            Case("rule body", "package p\n\nr := x${N - 1} if {\n${steps.joinToString("\n")}\n}\n", "x := data.p.r", Num(N - 1)),
            Case("query", null, steps.joinToString("; ") + "; x := x${N - 1}", Num(N - 1)),
        )
    }
}
