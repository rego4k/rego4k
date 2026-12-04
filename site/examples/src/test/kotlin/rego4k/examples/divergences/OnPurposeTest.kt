package rego4k.examples.divergences

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.errors.RegoException
import rego4k.examples.divergences.Fragments.code
import rego4k.examples.divergences.Fragments.policy
import rego4k.examples.divergences.Fragments.rego
import rego4k.stdlib.regex.JavaRegexEngine
import rego4k.stdlib.stdlib
import rego4k.values.Bool
import rego4k.values.Num
import rego4k.values.Value

/**
 * The fragments of the divergences that rego4k has on purpose: the regex, base data, and the order of a set term or
 * an object term.
 */
class OnPurposeTest {
    @Test
    fun `java util regex gives other results than RE2`() {
        val fragment = """
            # example divergences-regex
            # OPA: false   java.util.regex: true (a look-ahead)
            regex.is_valid("(?=a)")
            # OPA: true   java.util.regex: false (it reads the characters : a l p h)
            regex.match("[[:alpha:]]", "b")
            # OPA: false   java.util.regex: true ($ also matches before a final \n)
            regex.match("a$", "a\n")
            # x of 53 characters: OPA takes 10 ms, java.util.regex does not end in 60 s
            regex.match("^(.*a){12}$", x)
            # example end
        """.trimIndent()
        // The fourth call does not end in 60 s with java.util.regex, so the test does not run it.
        val calls = code(fragment).take(3)
        val java = Rego(Builtins.Pure.stdlib(JavaRegexEngine))
        assertEquals(listOf(Bool.TRUE, Bool.FALSE, Bool.TRUE), calls.map { java.evalTerm(it) })
        assertEquals(listOf(Bool.FALSE, Bool.TRUE, Bool.FALSE), calls.map { rego.evalTerm(it) })
    }

    @Test
    fun `the base data wins over a rule at the same path`() {
        val module = """
            # example divergences-base-data
            package p

            # with the data {"p": {"x": 5}}: OPA gives a compile error,
            # rego4k gives data.p.x == 5
            x := 1
            # example end
        """.trimIndent()
        val data = Value.of("p" to Value.of("x" to 5))
        assertEquals(Num(5), policy(module).eval("data.p.x", data = data))
    }

    @Test
    fun `rego4k iterates an object term in the order of its keys`() {
        val query = """
            # example divergences-term-order
            x := "a"
            # OPA: k = "b" first, because a string term comes before a var term
            some k, v in {x: 1, "b": 2}
            # strict: OPA: the error for "b"   rego4k: the error for "a"
            to_number(k)
            # example end
        """.trimIndent()
        val error = assertThrows<RegoException> { rego.compile(emptyMap()).query(query, strictBuiltinErrors = true) }
        assertEquals("to_number: strconv.ParseFloat: parsing \"a\": invalid syntax", error.message)
    }

    @Test
    fun `rego4k gives the items of a set term to an array comprehension in the order of values`() {
        val query = """
            # example divergences-term-order-values
            # with the data {"n": 1}: OPA: x = [3, 1]   rego4k: x = [1, 3]
            x := [z | some z in {3, data.n}]
            # example end
        """.trimIndent()
        val solution = Fragments.solutions(query, data = Value.of("n" to 1)).single()
        assertEquals(Value.of(listOf(1, 3)), solution["x"])
    }
}
