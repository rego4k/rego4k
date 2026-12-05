package rego4k.site.codeblocks

import rego4k.parser.grammar.RegoTokenKind
import rego4k.parser.grammar.RegoTokens

/** A kind of token that has a colour in a code block, with the class of the design system (`.code .kw`). */
enum class TokenKind(val cssClass: String) { KEYWORD("kw"), STRING("str"), COMMENT("cm") }

/** A token of the [kind] from [start] (inclusive) to [end] (exclusive) in its source. */
data class Token(val kind: TokenKind, val start: Int, val end: Int)

/** The HTML of code in a code block: the text, with a `span` for each keyword, string and comment. */
object Colours {
    /**
     * The HTML of [code] in the [language]. Rego has the tokens of rego4k's own scanner (`RegoTokens`). Kotlin, Java
     * and a Gradle build file have the tokens of [CodeTokens]. Other languages have no colours.
     */
    fun html(language: String, code: String): String {
        val tokens = when (language) {
            "rego" -> regoTokens(code)
            "kotlin", "gradle" -> CodeTokens.kotlin(code)
            "java" -> CodeTokens.java(code)
            else -> emptyList()
        }
        val html = StringBuilder()
        var i = 0
        for (token in tokens) {
            html.append(escape(code.substring(i, token.start)))
            html.append("<span class=\"${token.kind.cssClass}\">").append(escape(code.substring(token.start, token.end))).append("</span>")
            i = token.end
        }
        return html.append(escape(code.substring(i))).toString()
    }

    private fun regoTokens(code: String) = RegoTokens.of(code).mapNotNull { token ->
        val kind = when (token.kind) {
            RegoTokenKind.KEYWORD -> TokenKind.KEYWORD
            RegoTokenKind.STRING -> TokenKind.STRING
            RegoTokenKind.COMMENT -> TokenKind.COMMENT
            else -> null
        }
        kind?.let { Token(it, token.start, token.end) }
    }

    /** The text as HTML text: `&`, `<`, `>` and `"` as references. */
    fun escape(text: String): String = text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
