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
 * The fragments of the divergences that rego4k has on purpose: the precision of numbers, the regex, base data, and the
 * order of a set term or an object term.
 */
class OnPurposeTest {
    @Test
    fun `rego4k computes the numbers exactly`() {
        val fragment = """
            # example divergences-precision
            round(12345678901234567890123)  # OPA: 12345678901234567889920          rego4k: 12345678901234567890123
            floor(1e30 + 0.5)               # OPA: 1000000000000000000024696061952  rego4k: 10 to the power 30
            ceil(1e28)                      # OPA: 9999999999999999999731564544     rego4k: 10 to the power 28
            ceil(1e400)                     # OPA: 10000000000000000000281880683947... (401 digits)
                                            # rego4k: exactly 10 to the power 400
            # example end
        """.trimIndent()
        val exact = listOf("12345678901234567890123", "1e30", "1e28", "1e400")
        assertEquals(exact.map { Bool.TRUE }, code(fragment).zip(exact).map { (call, value) -> rego.evalTerm("$call == $value") })
    }

    @Test
    fun `java util regex gives other results than RE2`() {
        val fragment = """
            # example divergences-regex
            regex.is_valid("(?=a)")          # OPA: false  java.util.regex: true (a look-ahead)
            regex.match("[[:alpha:]]", "b")  # OPA: true   java.util.regex: false (it reads the characters : a l p h)
            regex.match("a$", "a\n")         # OPA: false  java.util.regex: true ($ also matches before a final \n)
            regex.match("^(.*a){12}$", x)    # x of 53 characters: OPA takes 10 ms, java.util.regex does not end in 60 s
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

            x := 1   # with the data {"p": {"x": 5}}: OPA gives a compile error, rego4k gives data.p.x == 5
            # example end
        """.trimIndent()
        val data = Value.of(mapOf("p" to mapOf("x" to 5)))
        assertEquals(Num(5), policy(module).eval("data.p.x", data = data))
    }

    @Test
    fun `rego4k iterates an object term in the order of its keys`() {
        val query = """
            # example divergences-term-order
            x := "a"
            some k, v in {x: 1, "b": 2}   # OPA: k = "b" first, because a string term comes before a var term
            to_number(k)                  # strict: OPA: the error for "b"   rego4k: the error for "a"
            # example end
        """.trimIndent()
        val error = assertThrows<RegoException> { rego.compile(emptyMap()).query(query, strictBuiltinErrors = true) }
        assertEquals("to_number: strconv.ParseFloat: parsing \"a\": invalid syntax", error.message)
    }
}
