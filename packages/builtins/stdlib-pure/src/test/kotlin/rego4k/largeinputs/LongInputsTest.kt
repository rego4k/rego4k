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
 * `StackOverflowError`. The nestings also examine the compiler and the evaluator (see [evaluatedNestings]). Before the
 * fix, 300 levels of collections in comprehensions overflowed the stack of the compiler, and an object key nested
 * 10000 levels deep overflowed the stack in the hash of the term.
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
    @MethodSource("nestings")
    fun `a deep nesting does not overflow the stack of the parser`(nesting: Nesting) {
        onSmallStackInLinearTime(nesting.name, DEEP) { depth -> parse(nesting.term(depth)) }
    }

    @ParameterizedTest
    @MethodSource("evaluatedNestings")
    fun `a deep nesting compiles and evaluates on a small stack`(case: Evaluated) {
        fun run(depth: Int) = case.outcome(depth) to evaluate(case.nesting.term(depth))
        val (expected, outcome) =
            if (case.linear) onSmallStackInLinearTime(case.toString(), case.depth, ::run) else onSmallStack(case.toString()) { run(case.depth) }
        assertEquals(expected, outcome)
    }

    @ParameterizedTest
    @MethodSource("quadraticCases")
    fun `a deep chain of and, or and not, and a deep pattern, compile and evaluate on a small stack`(case: Case) {
        val sized = case.of(case.size)
        val x = onSmallStack(case.name) { rego.compile(mapOf(RegoFileName("p.rego") to RegoFile(sized.module!!))).query(sized.query).single()["x"] }
        assertEquals(sized.expected, x)
    }

    /** The value of `data.p.r` for the rule `r := term` in a module with the rule `a := [0]`, or the message of its error. */
    private fun evaluate(term: String): Any? = try {
        rego.compile(mapOf(RegoFileName("p.rego") to RegoFile("package p\n\na := [0]\n\nr := $term\n"))).query("x := data.p.r").single()["x"]
    } catch (e: RegoException) {
        e.message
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

    /**
     * A [nesting] [depth] levels deep in the rule `r` of a module that also has the rule `a := [0]`, and the value of
     * `data.p.r` or the message of the error of the compile for a depth ([outcome]). If [linear] is true, the time must
     * grow linearly with the depth (see [onSmallStackInLinearTime]). If not, the test does not examine the time.
     */
    class Evaluated(val nesting: Nesting, val depth: Int, val linear: Boolean, val outcome: (depth: Int) -> Any?) {
        override fun toString() = "${nesting.name} $depth levels deep"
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

        /**
         * Each case is [QUADRATIC] levels deep. Before the fix, 1000 levels of each case overflowed the stack: the
         * compiler walked the operands of `and` and `or`, the bodies of `not { }` and the items of a pattern with a
         * recursion. The time of the pattern grew exponentially with the depth. OPA 1.23.0 gives the same results for
         * 300 levels.
         */
        @JvmStatic
        fun quadraticCases() = listOf(
            Case("chain of or", QUADRATIC) { n ->
                Sized(logic { (0 until n).joinToString(" or ") { "input.a == $it" } }, "x := data.p.r with input.a as ${n - 1}", Bool.TRUE)
            },
            Case("chain of and", QUADRATIC) { n -> Sized(logic { (0 until n).joinToString(" and ") { "input.a >= -$it" } }, "x := data.p.r with input.a as 1", Bool.TRUE) },
            // An even number of `not` gives the value of `input.a`.
            Case("nested not bodies", QUADRATIC) { n -> Sized(logic { "not { ".repeat(n) + "input.a" + " }".repeat(n) }, "x := data.p.r with input.a as 1", Bool.TRUE) },
            // Each side has an unbound var at each other level, so the compiler and the evaluator unify the arrays item by item.
            Case("patterns with vars on both sides", QUADRATIC) { n ->
                val left = (0 until n).joinToString("") { if (it % 2 == 0) "[a$it, " else "[1, " } + "0" + "]".repeat(n)
                val right = (0 until n).joinToString("") { if (it % 2 == 0) "[1, " else "[a$it, " } + "0" + "]".repeat(n)
                Sized("package p\n\nr := a0 if { $left = $right }\n", "x := data.p.r", Num(1))
            },
        )

        /** A module with `import rego.v2` and the rule `r if { body }`. */
        private fun logic(body: () -> String) = "package p\n\nimport rego.v2\n\nr if { ${body()} }\n"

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
            comprehensionHeads, operatorsAfterItems, unionsAfterItems, setUnionsAfterItems, objectKeys,
            Nesting("unterminated arrays", "[", "1", ""),
            collectionsInComprehensions,
        )

        private val comprehensionHeads = Nesting("comprehension heads", "[", "1", " | true]")
        private val operatorsAfterItems = Nesting("operators after items", "[", "1", "] + 1")
        private val unionsAfterItems = Nesting("unions after items", "[x | ", "1", ", 1]")
        private val setUnionsAfterItems = Nesting("set unions after items", "{x | ", "1", ", 1}")
        private val collectionsInComprehensions = Nesting("collections in comprehensions", "[{\"k\": {", "[z | z := 1]", "}}]")

        private val objectKeys = Nesting("object keys", "{", "1", ": 1}")

        /**
         * Each nesting that the parser can read, compiled and evaluated [DEEP] levels deep. OPA 1.23.0 gives the same results
         * for 300 levels, and for 12 levels of the nestings of comprehensions, of template strings and of object keys.
         * OPA needs more than 300 s for 300 levels of these.
         *
         * OPA's type checker examines each comprehension again for each comprehension around it (`checkClosures`), so
         * its time grows exponentially with the depth of nested comprehensions. rego4k does the same, so that it gives
         * the same errors. The static key of the type of an object is the JSON text of the key (`ast.JSON` in OPA). The
         * text of a key that is an object escapes the text of its own key again, so its length doubles with each level.
         * Thus the nestings of comprehensions, of template strings and of object keys are only [EXPONENTIAL] levels deep.
         */
        @JvmStatic
        fun evaluatedNestings() = listOf(
            Evaluated(arrays, DEEP, true) { depth -> nested(Num(1), depth) { Arr(it) } },
            Evaluated(sets, DEEP, true) { depth -> nested(Num(1), depth) { SetV.of(it) } },
            Evaluated(objects, DEEP, true) { depth -> nested(Num(1), depth) { Obj.of("a" to it) } },
            Evaluated(parentheses, DEEP, true) { Num(1) },
            Evaluated(refs, DEEP, true) { Num(0) },
            Evaluated(calls, DEEP, true) { Num(1) },
            Evaluated(arrayComprehensions, EXPONENTIAL, false) { depth -> nested(Num(1), depth) { Arr(it) } },
            Evaluated(setComprehensions, EXPONENTIAL, false) { depth -> nested(Num(1), depth) { SetV.of(it) } },
            Evaluated(objectComprehensions, EXPONENTIAL, false) { depth -> nested(Num(1), depth) { Obj(listOf(Num(1) to it)) } },
            Evaluated(templateStrings, EXPONENTIAL, false) { Str("1") },
            Evaluated(comprehensionHeads, EXPONENTIAL, false) { depth -> nested(Num(1), depth) { Arr(it) } },
            Evaluated(operatorsAfterItems, DEEP, true) { "plus: invalid argument(s)" },
            Evaluated(unionsAfterItems, DEEP, true) { "var x is unsafe" },
            Evaluated(setUnionsAfterItems, DEEP, true) { "var x is unsafe" },
            Evaluated(objectKeys, EXPONENTIAL, false) { depth -> nested(Num(1), depth) { Obj(listOf(it to Num(1))) } },
            Evaluated(collectionsInComprehensions, QUADRATIC, false) { depth -> nested(Arr(Num(1)), depth) { Arr(Obj.of("k" to SetV.of(it))) } },
        )

        /** [inner] in [depth] levels of [level]. A loop makes the value, so the test does not overflow the stack. */
        private fun nested(inner: Value, depth: Int, level: (Value) -> Value): Value = (0 until depth).fold(inner) { v, _ -> level(v) }

        /**
         * The depth of the nestings in [evaluatedNestings] whose time grows exponentially with the depth, as in OPA. The
         * test does not examine their time.
         */
        private const val EXPONENTIAL = 12

        /**
         * The depth of the cases whose time grows with the square of the depth, and of the collections in
         * comprehensions in [evaluatedNestings]. Each nested operand of `and` or `or`, each `not { }` body and each
         * level of a pattern is a body or a term that the checks of the compiler examine again with the levels below
         * it. Thus 10000 levels of `or` compile in about 100 s, without an overflow of the stack. The test does not
         * examine the time of these cases.
         *
         * For the collections in comprehensions in [evaluatedNestings], the evaluator examines the items of a
         * collection that is not constant before it evaluates them (see `evalTerms`), and each examination walks the
         * nesting below the item. Thus the time of the evaluation grows with the square of the depth: 1000 levels take
         * about 1.3 s, and 3000 levels about 10 s. The compile of 10000 levels takes less than 1 s. Thus the test does not
         * examine the time of this nesting.
         */
        private const val QUADRATIC = 1000

        /** The depth of a nesting that must parse in less than 10 s. The old parser needed more than 30 s for 24 levels. */
        private const val SHALLOW = 30

        /** The depth of a chain of rules or functions, and the number of rule reads in one body. */
        private const val DEEP = 10_000

        /** A module with the rules that [rule] gives for 0, 1, ..., [depth] - 1. */
        private fun chain(depth: Int, rule: (Int) -> String) = "package p\n\n" + (0 until depth).joinToString("\n", postfix = "\n", transform = rule)
    }
}
