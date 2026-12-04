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
import rego4k.stdlib.regex.JavaRegexEngine

/**
 * A large array, set or object must not use the stack in proportion to its size, and its time must grow linearly with
 * its size. Each case runs on a thread with a stack of 512 KB, with [N] elements and with [N] / 10 elements (see
 * [onSmallStackInLinearTime]). Before the fix, 3000 elements gave a `StackOverflowError`. Later, a search in `evalList`
 * made an array literal of [N] numbers take 30 s.
 */
class LargeCollectionsTest {
    private val rego = Rego(Builtins.stdlib.pure(JavaRegexEngine))

    /** A case: its name, and its module (or none), query, input and expected value of `x` for a size. */
    class Case(val name: String, val of: (size: Int) -> Sized) {
        override fun toString() = name
    }

    class Sized(val module: String?, val query: String, val input: Value? = null, val expected: Value)

    @ParameterizedTest
    @MethodSource("cases")
    fun `a large collection does not overflow the stack and takes linear time`(case: Case) {
        val (expected, x) = onSmallStackInLinearTime(case.name, N) { size ->
            val sized = case.of(size)
            val modules = sized.module?.let { mapOf(RegoFileName("p.rego") to RegoFile(it)) } ?: emptyMap()
            sized.expected to rego.compile(modules).query(sized.query, sized.input).single()["x"]
        }
        assertEquals(expected, x)
    }

    companion object {
        private const val N = 100_000

        /** `0, 1, ..., n - 1`. */
        private fun numbers(n: Int) = (0 until n).joinToString(", ")

        @JvmStatic
        fun cases() = listOf(
            Case("array literal") { n -> Sized(null, "x := count([${numbers(n)}])", expected = Num(n)) },
            Case("set literal") { n -> Sized(null, "x := count({${numbers(n)}})", expected = Num(n)) },
            Case("object literal") { n -> Sized(null, "x := count({${(0 until n).joinToString(", ") { "\"k$it\": $it" }}})", expected = Num(n)) },
            Case("refs that bind no var") { n ->
                Sized(null, "a := [${numbers(n)}]; x := count([${(0 until n).joinToString(", ") { "a[$it]" }}])", expected = Num(n))
            },
            Case("unification of two literals") { n -> Sized(null, "[${numbers(n)}] = [${numbers(n)}]; x := true", expected = Bool.TRUE) },
            Case("pattern of vars") { n ->
                Sized(null, "[${(0 until n).joinToString(", ") { "v$it" }}] = [${numbers(n)}]; x := v${n - 1}", expected = Num(n - 1))
            },
            Case("comprehension") { n -> Sized(null, "x := count([i | some i in numbers.range(1, $n)])", expected = Num(n)) },
            Case("rule head") { n -> Sized("package p\n\nr := [${numbers(n)}]\n", "x := count(data.p.r)", expected = Num(n)) },
            Case("array from input") { n -> Sized(null, "x := count([v | some v in input])", Arr((0 until n).map { Num(it) }), Num(n)) },
        )
    }
}
