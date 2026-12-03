package rego4k.debugger.colours

import rego4k.debugger.models.TokenClass
import rego4k.optins.Rego4kVolatile

/**
 * The tokens of a JSON text, to colour it: strings, numbers, `true`, `false` and `null`, and punctuation. It reads any
 * text, also a text that is not JSON: it never fails. A character that starts no token of JSON is [TokenClass.ILLEGAL].
 */
@Rego4kVolatile fun jsonTokens(source: String): List<Token> {
    val tokens = ArrayList<Token>()
    var i = 0
    while (i < source.length) {
        val c = source[i]
        val end = when {
            c == ' ' || c == '\t' || c == '\r' || c == '\n' -> { i++; continue }
            c == '"' -> stringEnd(source, i + 1)
            c == '-' || c in '0'..'9' -> (i + 1 until source.length).firstOrNull { source[it] !in NUMBER } ?: source.length
            c.isLetter() -> (i + 1 until source.length).firstOrNull { !source[it].isLetter() } ?: source.length
            else -> i + 1
        }
        val text = source.substring(i, end)
        val kind = when {
            c == '"' -> TokenClass.STRING
            c == '-' || c in '0'..'9' -> TokenClass.NUMBER
            text == "true" || text == "false" || text == "null" -> TokenClass.KEYWORD
            c in "{}[]:," -> TokenClass.PUNCTUATION
            else -> TokenClass.ILLEGAL
        }
        tokens += Token(kind, i, end)
        i = end
    }
    return tokens
}

/** The characters of a JSON number after its first character. */
private const val NUMBER = "0123456789.eE+-"

/** The end of a string whose text starts at [i]: after its closing quote, or at the end of its line. */
private fun stringEnd(s: String, i: Int): Int {
    var j = i
    while (j < s.length && s[j] != '"' && s[j] != '\n') j += if (s[j] == '\\') 2 else 1
    return if (j < s.length && s[j] == '"') j + 1 else minOf(j, s.length)
}
