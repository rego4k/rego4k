package rego4k.largeinputs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.errors.RegoException
import rego4k.parser.grammar.RegoParser
import rego4k.stdlib.stdlib
import rego4k.values.*
import java.time.Duration

/**
 * A long rule body, a long query, a long chain of operators and a policy with many rules must not use the stack in
 * proportion to their length, and the time of their compile and evaluation must grow linearly with the length. Each
 * case has [N] expressions, operands or rules. It runs on a small stack, with [N] and with [N] / 10 (see
 * [onSmallStackInLinearTime]). OPA 1.23.0 gives the same results.
 *
 * Before the fix, a body of 500 expressions gave a `StackOverflowError`, and the compile of a body of 2000 expressions
 * did not end in 60 s. A chain of 10000 operators and a chain of 10000 rules gave a `StackOverflowError`. If the compile
 * or the evaluation becomes quadratic again, the time of [N] becomes much more than 10 times the time of [N] / 10.
 *
 * The cases with [DEEP] levels examine the trampoline of the evaluator: each level is a nested call. Before the
 * trampoline, a chain of 150 rules from its start, or 150 rule reads in one body, gave a `StackOverflowError` on a stack of 1 MB.
 *
 * The nestings examine the parser. Before the fix, the parser read the first item of brackets two times, so the time of
 * the parse doubled with each level: arrays nested 24 levels deep took 24 s. A nesting of 200 levels gave a
 * `StackOverflowError`.
 */
class LongInputsTest {
    private val rego = Rego(Builtins.stdlib)

    /** A case: its name, its size, and its module (or none), query and expected value of `x` for a size. */
    class Case(val name: String, val size: Int, val of: (size: Int) -> Sized) {
        override fun toString() = name
    }

    class Sized(val module: String?, val query: String, val expected: Value)

    @ParameterizedTest
    @MethodSource("cases")
    fun `a long input does not overflow the stack and takes linear time`(case: Case) {
        val (expected, x) = onSmallStackInLinearTime(case.name, case.size) { size ->
            val sized = case.of(size)
            val modules = sized.module?.let { mapOf(RegoFileName("p.rego") to RegoFile(it)) } ?: emptyMap()
            sized.expected to rego.compile(modules).query(sized.query).single()["x"]
        }
        assertEquals(expected, x)
    }

    /** A parse that doubles its time with each level takes minutes for [SHALLOW] levels. A linear parse takes milliseconds. */
    @ParameterizedTest
    @MethodSource("nestings")
    fun `the time of the parse does not grow exponentially with the depth of the nesting`(nesting: Nesting) {
        assertTimeoutPreemptively(Duration.ofSeconds(10)) { parse(nesting.term(SHALLOW)) }
    }

    @ParameterizedTest
    @MethodSource("deepNestings")
    fun `a deep nesting does not overflow the stack of the parser`(nesting: Nesting) {
        onSmallStackInLinearTime(nesting.name, DEEP) { depth -> parse(nesting.term(depth)) }
    }

    /** The module of the rule `x := term`, or its parse error. */
    private fun parse(term: String): Any = try {
        RegoParser.parseModule("package p\n\nx := $term\n")
    } catch (e: RegoException) {
        e
    }

    /** A term nested in itself: [open] for each level, then [inner], then [close] for each level. */
    class Nesting(val name: String, val open: (Int) -> String, val inner: String, val close: String) {
        constructor(name: String, open: String, inner: String, close: String) : this(name, { open }, inner, close)

        /** The term nested [depth] levels deep. [open] gets the number of the level. */
        fun term(depth: Int) = (0 until depth).joinToString("", transform = open) + inner + close.repeat(depth)

        override fun toString() = name
    }

    companion object {
        private const val N = 20_000

        /** `x0 := 0`, `x1 := x0 + 1`, ..., `x(n-1) := x(n-2) + 1`: each expression uses the expression before it. */
        private fun steps(n: Int) = listOf("x0 := 0") + (1 until n).map { "x$it := x${it - 1} + 1" }

        /** `1 + 1 + ... + 1`: the parser makes a tree of calls of `plus` that is n - 1 levels deep. */
        private fun ones(n: Int) = (0 until n).joinToString(" + ") { "1" }

        @JvmStatic
        fun cases() = listOf(
            Case("rule body", N) { n -> Sized("package p\n\nr := x${n - 1} if {\n${steps(n).joinToString("\n")}\n}\n", "x := data.p.r", Num(n - 1)) },
            Case("query", N) { n -> Sized(null, steps(n).joinToString("; ") + "; x := x${n - 1}", Num(n - 1)) },
            Case("chain of operators", N) { n -> Sized(null, "x := ${ones(n)}", Num(n)) },
            Case("chain of operators in a rule head", N) { n -> Sized("package p\n\nr := ${ones(n)}\n", "x := data.p.r", Num(n)) },
            Case("chain of refs with a with modifier", N) { n ->
                Sized(null, "x := ${(0 until n).joinToString(" + ") { "input.a" }} with input.a as 1", Num(n))
            },
            Case("chain of operators in not", N) { n -> Sized(null, "not ${ones(n)} == 0; x := 1", Num(1)) },
            Case("chain of operators in print", N) { n -> Sized(null, "print(${ones(n)}); x := 1", Num(1)) },
            Case("chain of operators in a ref path", N) { n -> Sized(null, "x := {$n: 7}[${ones(n)}]", Num(7)) },
            Case("chain of operators in a template string", N) { n -> Sized(null, "x := $\"{${ones(n)}}\"", Str("$n")) },
            Case("comprehensions in a rule body", N) { n ->
                Sized(
                    "package p\n\nr := x${n - 1} if {\nx0 := 0\n${(1 until n).joinToString("\n") { "x$it := count([y | y := x${it - 1}])" }}\n}\n",
                    "x := data.p.r", Num(1),
                )
            },
            Case("every in a rule body", N) { n ->
                Sized(
                    "package p\n\nr := x${n - 1} if {\nx0 := [0]\n${(1 until n).joinToString("\n") { "every y in x${it - 1} { y == 0 }\nx$it := x${it - 1}" }}\n}\n",
                    "x := data.p.r", Arr(listOf(Num(0))),
                )
            },
            // Only the last entry of each collection continues in the loop. The entries before it need a nested call.
            Case("some in a query", N) { n -> Sized(null, (0 until n).joinToString("; ") { "some x$it in [-1, $it]; x$it = $it" } + "; x := x${n - 1}", Num(n - 1)) },
            Case("some in a rule body", N) { n ->
                Sized("package p\n\nr := x${n - 1} if {\n${(0 until n).joinToString("\n") { "some x$it in [$it]" }}\n}\n", "x := data.p.r", Num(n - 1))
            },
            Case("many rules", N) { n -> Sized("package p\n\n" + (0 until n).joinToString("\n") { "r$it := $it" } + "\n", "x := data.p.r${n - 1}", Num(n - 1)) },
            Case("chain of rules", N) { n ->
                Sized("package p\n\n" + (0 until n).joinToString("\n") { "r$it := r${it + 1}" } + "\nr$n := 1\n", "x := data.p.r${n - 1}", Num(1))
            },
            Case("chain of rules from its start", DEEP) { n -> Sized(chain(n) { "r$it := r${it + 1}" } + "r$n := 1\n", "x := data.p.r0", Num(1)) },
            Case("rule reads in a rule body", DEEP) { n ->
                Sized(
                    "package p\n\n" + (0 until n).joinToString("\n") { "r$it := $it" } + "\ns := m if {\n" +
                        (0 until n).joinToString("\n") { "r$it == $it" } + "\nm := $n\n}\n",
                    "x := data.p.s", Num(n),
                )
            },
            Case("rule reads in a query", DEEP) { n ->
                Sized("package p\n\n" + (0 until n).joinToString("\n") { "r$it := $it" } + "\n", (0 until n).joinToString("; ") { "data.p.r$it == $it" } + "; x := 1", Num(1))
            },
            Case("chain of functions", DEEP) { n -> Sized(chain(n) { "f$it(x) := f${it + 1}(x + 1)" } + "f$n(x) := x\n", "x := data.p.f0(0)", Num(n)) },
            Case("chain of every", DEEP) { n -> Sized(chain(n) { "r$it if every y in [$it] { y == $it; r${it + 1} }" } + "r$n := true\n", "x := data.p.r0", Bool.TRUE) },
            Case("chain of comprehensions", DEEP) { n -> Sized(chain(n) { "r$it := [y | some y in r${it + 1}]" } + "r$n := [1]\n", "x := data.p.r0", Arr(listOf(Num(1)))) },
            Case("chain of partial sets", DEEP) { n -> Sized(chain(n) { "r$it contains y if some y in r${it + 1}" } + "r$n contains 1\n", "x := data.p.r0", SetV(listOf(Num(1)))) },
            Case("chain of not", DEEP) { n -> Sized(chain(n) { "r$it if not n$it\nn$it if not r${it + 1}" } + "r$n := true\n", "x := data.p.r0", Bool.TRUE) },
        )

        private val arrays = Nesting("arrays", "[", "1", "]")
        private val sets = Nesting("sets", "{", "1", "}")
        private val objects = Nesting("objects", "{\"a\": ", "1", "}")
        private val parentheses = Nesting("parentheses", "(", "1", ")")
        private val refs = Nesting("refs", "a[", "0", "]")
        private val calls = Nesting("calls", "abs(", "-1", ")")
        private val arrayComprehensions = Nesting("array comprehensions", { "[a$it | a$it := " }, "1", "]")
        private val setComprehensions = Nesting("set comprehensions", { "{a$it | a$it := " }, "1", "}")
        private val objectComprehensions = Nesting("object comprehensions", { "{1: a$it | a$it := " }, "1", "}")
        private val templateStrings = Nesting("template strings", "$\"{", "1", "}\"")

        /**
         * Each kind of brackets, comprehensions and template strings. Also the nestings that made the old parser read a
         * term again at each level: a term in the head of a comprehension, an operator or a `|` after the first item, an
         * object key, and brackets without an end.
         */
        @JvmStatic
        fun nestings() = listOf(
            arrays, sets, objects, parentheses, refs, calls, arrayComprehensions, setComprehensions, objectComprehensions, templateStrings,
            Nesting("comprehension heads", "[", "1", " | true]"),
            Nesting("operators after items", "[", "1", "] + 1"),
            Nesting("unions after items", "[x | ", "1", ", 1]"),
            Nesting("set unions after items", "{x | ", "1", ", 1}"),
            objectKeys,
            Nesting("unterminated arrays", "[", "1", ""),
            Nesting("collections in comprehensions", "[{\"k\": {", "[z | z := 1]", "}}]"),
        )

        private val objectKeys = Nesting("object keys", "{", "1", ": 1}")

        /**
         * The [nestings] that the parser can read [DEEP] levels deep. An object key is not one of them: the parser puts
         * the keys in a map, and the hash of a term is a recursion over the term.
         */
        @JvmStatic
        fun deepNestings() = nestings() - objectKeys

        /** The depth of a nesting that must parse in less than 10 s. The old parser needed more than 30 s for 24 levels. */
        private const val SHALLOW = 30

        /** The depth of a chain of rules or functions, and the number of rule reads in one body. */
        private const val DEEP = 10_000

        /** A module with the rules that [rule] gives for 0, 1, ..., [depth] - 1. */
        private fun chain(depth: Int, rule: (Int) -> String) = "package p\n\n" + (0 until depth).joinToString("\n", postfix = "\n", transform = rule)
    }
}
