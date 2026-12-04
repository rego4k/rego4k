package rego4k.debugger.colours

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.debugger.models.EditorText
import rego4k.debugger.models.Field
import rego4k.debugger.models.TokenClass
import rego4k.debugger.models.TokenClass.COMMENT
import rego4k.debugger.models.TokenClass.ILLEGAL
import rego4k.debugger.models.TokenClass.KEYWORD
import rego4k.debugger.models.TokenClass.NUMBER
import rego4k.debugger.models.TokenClass.OPERATOR
import rego4k.debugger.models.TokenClass.PUNCTUATION
import rego4k.debugger.models.TokenClass.STRING
import rego4k.debugger.models.TokenClass.VAR
import rego4k.stdlib.stdlib
import rego4k.re2.Re2Engine

/** The colours of the editors: the tokens of Rego and JSON, and the marks of the errors. */
class ColoursTest {
    private val colours = Colours(Rego(Builtins.Pure.stdlib(Re2Engine)))

    /** The class and the text of each span that has a class. */
    private fun tokens(text: EditorText): List<Pair<TokenClass, String>> = text.spans.mapNotNull { span -> span.token?.let { it to span.text } }

    @Test
    fun `the spans of a module hold all its text, with the classes of its tokens`() {
        val source = "package app\n\n# a # comment\nallow if input.n > 1.5e+3\n"
        val module = colours.module("p.rego", source, readOnly = false)
        assertEquals(source, module.spans.joinToString("") { it.text })
        assertEquals(
            listOf(
                KEYWORD to "package", VAR to "app", COMMENT to "# a # comment", VAR to "allow", KEYWORD to "if",
                VAR to "input", PUNCTUATION to ".", VAR to "n", OPERATOR to ">", NUMBER to "1.5e+3",
            ),
            tokens(module),
        )
        assertEquals(emptyList<String>(), module.errors)
    }

    @Test
    fun `strings, raw strings and template strings with nested expressions`() {
        val query = colours.query("x := \$\"a {concat(\"#\", [\"}\"])} b\"; y := `raw # \"`", readOnly = false)
        assertEquals(
            listOf(
                VAR to "x", OPERATOR to ":=", STRING to "\$\"a {", VAR to "concat", PUNCTUATION to "(", STRING to "\"#\"",
                PUNCTUATION to ",", PUNCTUATION to "[", STRING to "\"}\"", PUNCTUATION to "]", PUNCTUATION to ")",
                STRING to "} b\"", PUNCTUATION to ";", VAR to "y", OPERATOR to ":=", STRING to "`raw # \"`",
            ),
            tokens(query),
        )
    }

    @Test
    fun `a parse error marks the span at its position, with OPA's message`() {
        val module = colours.module("p.rego", "package app\n\nallow if {\n\tx := \"abc\n}\n", readOnly = false)
        val marked = module.spans.first { it.error != null }
        assertEquals(STRING, marked.token)
        assertEquals("\"abc", marked.text)
        assertEquals(module.errors.first(), marked.error)
        assertTrue(marked.error!!.startsWith("p.rego:4: rego_parse_error")) { marked.error }
    }

    @Test
    fun `the error of an empty module marks a space at the start`() {
        val module = colours.module("p.rego", "", readOnly = false)
        assertEquals(listOf(" "), module.spans.map { it.text })
        assertEquals(module.errors.single(), module.spans.single().error)
    }

    @Test
    fun `an error at the end of a line marks a space at the end of the line, and the other characters keep their places`() {
        val source = "package app\nallow if {\n"
        val module = colours.module("p.rego", source, readOnly = false)
        val marked = module.spans.single { it.error != null }
        assertEquals(" ", marked.text)
        assertTrue(marked.error!!.contains("unexpected eof token")) { marked.error }
        assertEquals("package app\nallow if { \n", module.spans.joinToString("") { it.text })
    }

    @Test
    fun `JSON has strings, numbers, keywords and punctuation, and an error if it is not JSON`() {
        val input = colours.json(Field.INPUT, "the input", """{"a": [1, -2.5e10, true, null], "b # c": "x\"y"}""", readOnly = false)
        assertEquals(
            listOf(
                PUNCTUATION to "{", STRING to "\"a\"", PUNCTUATION to ":", PUNCTUATION to "[", NUMBER to "1", PUNCTUATION to ",",
                NUMBER to "-2.5e10", PUNCTUATION to ",", KEYWORD to "true", PUNCTUATION to ",", KEYWORD to "null",
                PUNCTUATION to "]", PUNCTUATION to ",", STRING to "\"b # c\"", PUNCTUATION to ":", STRING to "\"x\\\"y\"",
                PUNCTUATION to "}",
            ),
            tokens(input),
        )
        assertEquals(emptyList<String>(), input.errors)
        val broken = colours.json(Field.EDITOR, "data.json", "{\"a\": tru, \"b", readOnly = false)
        assertEquals(listOf(PUNCTUATION to "{", STRING to "\"a\"", PUNCTUATION to ":", ILLEGAL to "tru", PUNCTUATION to ",", STRING to "\"b"), tokens(broken))
        assertTrue(broken.errors.single().startsWith("data.json is not JSON")) { broken.errors.toString() }
    }
}
