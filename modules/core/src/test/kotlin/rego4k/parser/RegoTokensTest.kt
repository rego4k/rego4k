package rego4k.parser

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.parser.grammar.RegoTokenKind
import rego4k.parser.grammar.RegoTokenKind.COMMENT
import rego4k.parser.grammar.RegoTokenKind.ILLEGAL
import rego4k.parser.grammar.RegoTokenKind.KEYWORD
import rego4k.parser.grammar.RegoTokenKind.NUMBER
import rego4k.parser.grammar.RegoTokenKind.OPERATOR
import rego4k.parser.grammar.RegoTokenKind.PUNCTUATION
import rego4k.parser.grammar.RegoTokenKind.STRING
import rego4k.parser.grammar.RegoTokenKind.VAR
import rego4k.parser.grammar.RegoTokens

/** The tokens of a source, for an editor that colours Rego. A source that does not parse has tokens too. */
class RegoTokensTest {
    /** The kind and the text of each token of [source]. */
    private fun tokens(source: String): List<Pair<RegoTokenKind, String>> =
        RegoTokens.of(source).map { it.kind to source.substring(it.start, it.end) }

    @Test
    fun `a rule has keywords, vars, operators, punctuation, numbers and a comment`() {
        assertEquals(
            listOf(
                VAR to "allow", KEYWORD to "if", PUNCTUATION to "{", VAR to "input", PUNCTUATION to ".", VAR to "x",
                OPERATOR to ">=", NUMBER to "1.5e-3", PUNCTUATION to "}", COMMENT to "# yes",
            ),
            tokens("allow if { input.x >= 1.5e-3 }  # yes"),
        )
    }

    @Test
    fun `a hash in a string is not a comment, and a string can have an escaped quote`() {
        assertEquals(listOf(VAR to "x", OPERATOR to ":=", STRING to "\"a # \\\" b\"", COMMENT to "# c"), tokens("x := \"a # \\\" b\" # c"))
    }

    @Test
    fun `a raw string can have more than one line`() {
        assertEquals(listOf(STRING to "`a\n\"b\"`", VAR to "c"), tokens("`a\n\"b\"` c"))
    }

    @Test
    fun `an unterminated string ends at the end of its line, and a raw string at the end of the source`() {
        assertEquals(listOf(STRING to "\"abc", VAR to "x"), tokens("\"abc\nx"))
        assertEquals(listOf(VAR to "x", STRING to "`abc\ny"), tokens("x `abc\ny"))
    }

    @Test
    fun `the expressions of a template string have their own tokens, also with strings and braces in them`() {
        assertEquals(
            listOf(
                STRING to "$\"a {", VAR to "concat", PUNCTUATION to "(", STRING to "\"}\"", PUNCTUATION to ",",
                PUNCTUATION to "[", PUNCTUATION to "{", NUMBER to "1", PUNCTUATION to "}", PUNCTUATION to "]",
                PUNCTUATION to ")", STRING to "} \\{b} {", VAR to "x", STRING to "}\"", COMMENT to "# c",
            ),
            tokens("$\"a {concat(\"}\", [{1}])} \\{b} {x}\" # c"),
        )
        assertEquals(listOf(STRING to "\$`a {", VAR to "x", STRING to "}\nb`"), tokens("\$`a {x}\nb`"))
    }

    @Test
    fun `an unterminated template string ends at the end of its line, or in its expression at the end of the source`() {
        assertEquals(listOf(STRING to "$\"a", VAR to "x"), tokens("$\"a\nx"))
        assertEquals(listOf(STRING to "$\"a {", VAR to "x", OPERATOR to "+"), tokens("$\"a {x +"))
    }

    @Test
    fun `a character that starts no token is illegal`() {
        assertEquals(listOf(VAR to "a", ILLEGAL to "é", ILLEGAL to "!", VAR to "b", OPERATOR to "!="), tokens("a é!b !="))
    }
}
