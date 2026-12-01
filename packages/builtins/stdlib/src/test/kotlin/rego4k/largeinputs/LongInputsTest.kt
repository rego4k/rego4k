package rego4k.largeinputs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.stdlib.stdlib
import rego4k.values.*

/**
 * A long rule body, a long query, a long chain of operators and a policy with many rules must not use the stack in
 * proportion to their length, and the time of their compile and evaluation must grow linearly with the length. Each
 * case has [N] expressions, operands or rules. It runs on a small stack, and must end in a time limit (see [onSmallStackInTime]). OPA 1.23.0 gives the
 * same results.
 *
 * Before the fix, a body of 500 expressions gave a `StackOverflowError`, and the compile of a body of 2000 expressions
 * did not end in 60 s. A chain of 10000 operators and a chain of 10000 rules gave a `StackOverflowError`. If the compile
 * or the evaluation becomes quadratic again, a case does not end in the limit.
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
        assertEquals(case.expected, onSmallStackInTime(case.name) { rego.compile(modules).query(case.query).single()["x"] })
    }

    companion object {
        private const val N = 20_000

        /** `x0 := 0`, `x1 := x0 + 1`, ..., `x19999 := x19998 + 1`: each expression uses the expression before it. */
        private val steps = listOf("x0 := 0") + (1 until N).map { "x$it := x${it - 1} + 1" }

        /** `1 + 1 + ... + 1`: the parser makes a tree of calls of `plus` that is [N] - 1 levels deep. */
        private val ones = (0 until N).joinToString(" + ") { "1" }

        @JvmStatic
        fun cases() = listOf(
            Case("rule body", "package p\n\nr := x${N - 1} if {\n${steps.joinToString("\n")}\n}\n", "x := data.p.r", Num(N - 1)),
            Case("query", null, steps.joinToString("; ") + "; x := x${N - 1}", Num(N - 1)),
            Case("chain of operators", null, "x := $ones", Num(N)),
            Case("chain of operators in a rule head", "package p\n\nr := $ones\n", "x := data.p.r", Num(N)),
            Case("chain of refs with a with modifier", null, "x := ${(0 until N).joinToString(" + ") { "input.a" }} with input.a as 1", Num(N)),
            Case("chain of operators in not", null, "not $ones == 0; x := 1", Num(1)),
            Case("chain of operators in print", null, "print($ones); x := 1", Num(1)),
            Case("chain of operators in a ref path", null, "x := {$N: 7}[$ones]", Num(7)),
            Case("chain of operators in a template string", null, "x := $\"{$ones}\"", Str("$N")),            Case(
                "comprehensions in a rule body",
                "package p\n\nr := x${N - 1} if {\nx0 := 0\n${(1 until N).joinToString("\n") { "x$it := count([y | y := x${it - 1}])" }}\n}\n",
                "x := data.p.r", Num(1),
            ),
            Case(
                "every in a rule body",
                "package p\n\nr := x${N - 1} if {\nx0 := [0]\n${(1 until N).joinToString("\n") { "every y in x${it - 1} { y == 0 }\nx$it := x${it - 1}" }}\n}\n",
                "x := data.p.r", Arr(listOf(Num(0))),
            ),
            // Only the last entry of each collection continues in the loop. The entries before it need a nested call.
            Case("some in a query", null, (0 until N).joinToString("; ") { "some x$it in [-1, $it]; x$it = $it" } + "; x := x${N - 1}", Num(N - 1)),
            Case(
                "some in a rule body",
                "package p\n\nr := x${N - 1} if {\n${(0 until N).joinToString("\n") { "some x$it in [$it]" }}\n}\n",
                "x := data.p.r", Num(N - 1),
            ),
            Case("many rules", "package p\n\n" + (0 until N).joinToString("\n") { "r$it := $it" } + "\n", "x := data.p.r${N - 1}", Num(N - 1)),
            // The query reads only the end of the chain: the evaluation of a rule that uses another rule needs a nested call.
            Case("chain of rules", "package p\n\n" + (0 until N).joinToString("\n") { "r$it := r${it + 1}" } + "\nr$N := 1\n", "x := data.p.r${N - 1}", Num(1)),
        )
    }
}
