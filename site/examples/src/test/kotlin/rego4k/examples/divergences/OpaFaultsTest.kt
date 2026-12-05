package rego4k.examples.divergences

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.builtins.contexts.PrintHook
import rego4k.errors.RegoException
import rego4k.examples.divergences.Fragments.code
import rego4k.examples.divergences.Fragments.policy
import rego4k.examples.divergences.Fragments.solutions
import rego4k.values.Num
import rego4k.values.Value
import java.math.BigInteger

/** The fragments of the faults of OPA that rego4k does not copy. Each test checks the result of rego4k that the page states. */
class OpaFaultsTest {
    @Test
    fun `a with changes only its target`() {
        val query = """
            x := true
            # example divergences-with-source
            # OPA also changes data.p.base
            x with data.d as data.p.base with data.d.a as {}
            # after this query expression, data.d has the key a in OPA
            t := 1 with input as data.d with input.a as 2
            # example end
            base := data.p.base
            d := data.d
        """.trimIndent()
        val data = Value.of("p" to Value.of("base" to Value.of("k" to 1)), "d" to Value.of("k" to 0))
        val solution = solutions(query, data = data).single()
        assertEquals(Value.of("k" to 1), solution["base"])
        assertEquals(Value.of("k" to 0), solution["d"])
    }

    @Test
    fun `rego4k evaluates a ref in a with value`() {
        val query = """
            # example divergences-with-ref
            # OPA prints {"a": data.p.r}
            every v in [1] { v; x := data.d with data.d.a as data.p.r; print(x) }
            # example end
        """.trimIndent()
        val printed = mutableListOf<String>()
        val result = policy("package p\n\nr := 5\n").prepare(query).result(data = Value.of("d" to emptyMap<String, Any>()), printHook = PrintHook(printed::add))
        assertEquals(1, result.solutions.size)
        assertEquals(listOf("""{"a": 5}"""), printed)
    }

    @Test
    fun `a set has no duplicates`() {
        val query = """
            # example divergences-set-duplicates
            # OPA: 2 solutions   rego4k: 1 solution
            x = "p"; some y in {x, "p"}
            # example end
        """.trimIndent()
        assertEquals(1, solutions(query).size)
    }

    @Test
    fun `a var that an object key of its own pattern binds gets no value`() {
        val query = """
            # example divergences-object-key-pattern
            # rego4k: a solution without v; opa eval crashes when it writes v
            v = {v: 1}
            # example end
        """.trimIndent()
        assertEquals(listOf(emptyMap<String, Value>()), solutions(query))
        val error = assertThrows<RegoException> { solutions("$query\ncount(v) == 1") }
        assertTrue("var v is unbound" in error.message, error.message)
    }

    @Test
    fun `the later key of an object term wins`() {
        val query = """
            # example divergences-object-duplicate-keys
            x = "a"
            # both engines: o == {"a": 2} and count(o) == 1
            o := {"a": 1, x: 2}
            # OPA: 1   rego4k: 2
            o.a
            # OPA: 1, two times   rego4k: 2, one time
            some v in o
            # example end
        """.trimIndent()
        val o = Value.of("a" to 2)
        assertEquals(listOf(mapOf("x" to Value.of("a"), "o" to o, "v" to Num(2))), solutions(query))
        assertEquals(Num(2), solutions("$query\na := o.a").single()["a"])
    }

    @Test
    fun `print with a comprehension in a with value gives no binding`() {
        val query = """
            # example divergences-print-with
            # OPA gives the binding y = ["p"]
            print("p") with input.a as [x | y := 1]
            # example end
        """.trimIndent()
        assertEquals(listOf(emptyMap<String, Value>()), solutions(query))
    }

    @Test
    fun `print in the domain of every in a query gives the result of the rule`() {
        val query = """
            # example divergences-print-every
            # OPA: "print: arity mismatch"
            every m in [1 | print(input.x, 0)] { m }
            # OPA: eval_internal_error
            every m in [1 | print(1)] { m }
            # example end
        """.trimIndent()
        val input = Value.of("x" to 1)
        assertEquals(listOf(listOf(emptyMap<String, Value>()), listOf(emptyMap())), code(query).map { solutions(it, input) })
    }

    @Test
    fun `every in the domain of every in a query gives no binding`() {
        val query = """
            # example divergences-every-every
            # OPA gives the binding i = [true]
            every k in [1, 2] { k > 0 }; every e in [true | every i in [3] { i > 0 }] { e }
            # example end
        """.trimIndent()
        assertEquals(listOf(emptyMap<String, Value>()), solutions(query))
    }

    @Test
    fun `every in a comprehension in the body of every in a query gives no binding`() {
        val query = """
            # example divergences-every-every-body
            # OPA gives the binding e = [3]
            every m in [3] { x1 := {"p": m | every e, s in {} { e != {m}; t := s }} }
            # example end
        """.trimIndent()
        assertEquals(listOf(emptyMap<String, Value>()), solutions(query))
    }

    @Test
    fun `the body of a comprehension sees only the value of the outer var`() {
        val query = """
            # example divergences-comprehension-index
            # data {"d": {"a": "x"}}, strict: OPA: the error of to_number   rego4k: k = []
            y := data.d[x]
            k := [to_number("a") | x = "p"]
            # example end
        """.trimIndent()
        val data = Value.of("d" to Value.of("a" to "x"))
        val solution = Fragments.rego.compile(emptyMap()).query(query, data = data, strictBuiltinErrors = true).single()
        assertEquals(Value.of(emptyList<Any>()), solution["k"])
    }

    @Test
    fun `the time of a UUID before 1678 is negative`() {
        val query = """
            # example divergences-uuid-time
            # OPA: x = 6227451273709551616   rego4k: x = -12219292800000000000
            x := uuid.parse("00000000-0000-2000-8000-000000000000").time
            # example end
        """.trimIndent()
        assertEquals(Value.of(BigInteger("-12219292800000000000")), solutions(query).single()["x"])
    }

    @Test
    fun `an output of a call does not make a var safe for every`() {
        val query = """
            # example divergences-every-outputs
            # OPA accepts it, then eval_internal_error
            y[s] < sprintf(s, ["a"]); every z in ["p"] { y; z }; y = {"a": "a"}
            # example end
        """.trimIndent()
        val error = assertThrows<RegoException> { solutions(query) }
        assertTrue("is unsafe" in error.message, error.message)
    }

    @Test
    fun `every before the last call of a body is safe`() {
        val query = """
            # example divergences-every-before-call
            # OPA: "var x is unsafe"   rego4k: x == 1
            every y in [1] { x == y }; abs(1, x)
            # both engines: x == 1
            every y in [1] { x == y }; abs(1, x); true
            # example end
        """.trimIndent()
        assertEquals(listOf(Num(1), Num(1)), code(query).map { solutions(it).single()["x"] })
    }

    @Test
    fun `every before a read of the output of the last call comes after the call`() {
        val module = """
            package p

            r := x if { x := [1, 2][_] }
        """.trimIndent()
        val query = """
            # example divergences-every-after-read
            # OPA: no solution   rego4k: a conflict error
            every v in [1] { not k; data.p.r == v }; k; is_string(1, k)
            # example end
        """.trimIndent()
        val error = assertThrows<RegoException> { policy(module).query(query) }
        assertEquals(RegoException.CONFLICT, error.code)
    }

    @Test
    fun `an undeclared var of a template string in a query has the name of the source`() {
        val query = """
            # example divergences-template-query-name
            # OPA: "var __localq2__ is undeclared"   rego4k: "var x is undeclared"
            some x in [input.b[_]]; y := $"{x[0]}"
            # example end
        """.trimIndent()
        val error = assertThrows<RegoException> { solutions(query) }
        assertEquals("var x is undeclared", error.message)
    }

    @Test
    fun `rego4k finds the unsafe var of an expression with a closure`() {
        val module = """
            package p

            # example divergences-unsafe-closure
            # OPA accepts it, then eval_internal_error
            q contains x if { x = 1; {"a" | x} > unbound }
            # example end
        """.trimIndent()
        val error = assertThrows<RegoException> { policy(module) }
        assertTrue("var unbound is unsafe" in error.message, error.message)
    }

    @Test
    fun `rego4k finds the conflict of a rule whose value walk gives in a body that stops early`() {
        val module = """
            package p

            # example divergences-walk-early-exit
            # OPA: r is true   rego4k: a conflict error
            z := x if { walk([1], x) }
            r if { x := z }
            # example end
        """.trimIndent()
        val error = assertThrows<RegoException> { policy(module).eval("data.p.r") }
        assertTrue("rule data.p.z produced conflicting values" in error.message, error.message)
    }

    @Test
    fun `the type of an object term does not depend on the local vars of other rules`() {
        val rule = """
            r1 contains "q"

            # example divergences-local-var-order
            # rego4k: always a type error
            # OPA: no error if a rule before it has 7 or 8 local vars
            r3 if data.p.r1 in {data.z: r1, input: "p"}
            # example end
        """.trimIndent()
        for (count in 0..12) {
            val other = "other if { ${(0..count).joinToString("; ") { "v$it := $it" }} }"
            val error = assertThrows<RegoException> { policy("package p\n\n$other\n\n$rule") }
            assertTrue("match error" in error.message, error.message)
        }
    }
}
