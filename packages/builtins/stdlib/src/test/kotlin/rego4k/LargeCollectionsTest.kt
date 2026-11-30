package rego4k

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import rego4k.builtins.Builtins
import rego4k.stdlib.stdlib
import rego4k.values.*

/**
 * A large array, set or object must not use the stack in proportion to its size. Each case runs on a thread with a
 * stack of 512 KB, and has [N] elements. Before the fix, 3000 elements gave a `StackOverflowError`.
 */
class LargeCollectionsTest {
    private val rego = Rego(Builtins.stdlib)

    /** A case: the module (or none), the query, the input, and the expected value of `x`. */
    class Case(val name: String, val module: String?, val query: String, val input: Value? = null, val expected: Value) {
        override fun toString() = name
    }

    @ParameterizedTest
    @MethodSource("cases")
    fun `a large collection does not overflow the stack`(case: Case) {
        val modules = case.module?.let { mapOf(RegoFileName("p.rego") to RegoFile(it)) } ?: emptyMap()
        var result: Value? = null
        var failure: Throwable? = null
        val thread = Thread(null, {
            try {
                result = rego.compile(modules).query(case.query, case.input).single()["x"]
            } catch (e: Throwable) {
                failure = e
            }
        }, case.name, 512L * 1024)
        thread.start()
        thread.join()
        failure?.let { throw it }
        assertEquals(case.expected, result)
    }

    companion object {
        private const val N = 100_000
        private val numbers = (0 until N).joinToString(", ")
        private val big = Num(N)

        @JvmStatic
        fun cases() = listOf(
            Case("array literal", null, "x := count([$numbers])", expected = big),
            Case("set literal", null, "x := count({$numbers})", expected = big),
            Case("object literal", null, "x := count({${(0 until N).joinToString(", ") { "\"k$it\": $it" }}})", expected = big),
            Case("refs that bind no var", null, "a := [$numbers]; x := count([${(0 until N).joinToString(", ") { "a[$it]" }}])", expected = big),
            Case("unification of two literals", null, "[$numbers] = [$numbers]; x := true", expected = Bool.TRUE),
            Case("pattern of vars", null, "[${(0 until N).joinToString(", ") { "v$it" }}] = [$numbers]; x := v${N - 1}", expected = Num(N - 1)),
            Case("comprehension", null, "x := count([i | some i in numbers.range(1, $N)])", expected = big),
            Case("rule head", "package p\n\nr := [$numbers]\n", "x := count(data.p.r)", expected = big),
            Case("array from input", null, "x := count([v | some v in input])", Arr((0 until N).map { Num(it) }), big),
        )
    }
}
