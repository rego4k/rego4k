package rego4k.re2

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.errors.RegoException
import rego4k.stdlib.stdlib
import rego4k.values.*

/**
 * The limits of Go's parser. The patterns are too long for the YAML cases. The expected results come from OPA 1.23.0
 * (`regex.match(pattern, "")` with strict builtin errors).
 */
class GoParserLimitsTest {
    private val policy = Rego(Builtins.stdlib.pure(Re2Engine)).compile(emptyMap())

    private fun match(pattern: String, text: String = ""): String = try {
        policy.query("x := regex.match(input.p, input.s)", Obj.of("p" to Str(pattern), "s" to Str(text)), strictBuiltinErrors = true)
            .single().getValue("x").toString()
    } catch (e: RegoException) {
        e.message.substringAfter("regex.match: error parsing regexp: ").substringBefore(": `")
    }

    private fun nested(open: String, depth: Int, content: String, close: String = ")") = open.repeat(depth) + content + close.repeat(depth)

    @Test
    fun `counted repetitions in a counted repetition make at most 1000 copies`() {
        assertEquals("invalid repeat count", match("(a{1000}){1000}"))
        assertEquals("invalid repeat count", match("((a{100}){100}){100}"))
        assertEquals("invalid repeat count", match("((a{1000}){1000}){1000}"))
        assertEquals("invalid repeat count", match("(a{2}){501}"))
        assertEquals("false", match("(a{2}){500}"))
        assertEquals("invalid repeat count", match("(a{2}|b{3}){334}"))
        assertEquals("false", match("(a{2}|b{3}){333}"))
        assertEquals("invalid repeat count", match("((a{10})*){101}"))
        assertEquals("false", match("(a{10}){1,}"))
        assertEquals("invalid repeat count", match("(a{10}){0,101}"))
        assertEquals("invalid repeat count", match("(?:a{10}){101}"))
        assertEquals("false", match("(a{0}){1000}(b{1000})"))
        assertEquals("false", match("(a{2}){500}".repeat(3)))
    }

    @Test
    fun `the parse tree has a height of at most 1000`() {
        assertEquals("expression nests too deeply", match(nested("(", 1000, "a")))
        assertEquals("false", match(nested("(", 999, "a")))
        assertEquals("false", match(nested("(", 999, "ab")))
        assertEquals("false", match(nested("(", 999, "a|b")))
        assertEquals("true", match(nested("(", 998, "a*")))
        assertEquals("expression nests too deeply", match(nested("(", 999, "a*")))
        assertEquals("expression nests too deeply", match(nested("(", 50000, "a")))
        assertEquals("true", match(nested("(?:", 20000, "a"), "a"))
        assertEquals("false", match("[(]".repeat(2000)))
        assertEquals("false", match("\\(".repeat(2000)))
    }

    @Test
    fun `the program has at most 3355443 instructions`() {
        assertEquals("expression too large", match("(" + "a".repeat(3354) + "){1000}"))
        assertEquals("false", match("(" + "a".repeat(3000) + "){1000}"))
        assertEquals("false", match("a".repeat(4000) + "{1000}"))
        assertEquals("false", match("(a|b|c|d){1000}".repeat(900)))
    }
}
