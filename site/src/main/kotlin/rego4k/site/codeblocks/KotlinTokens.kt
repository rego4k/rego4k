package rego4k.site.codeblocks

/**
 * The keywords, the strings and the comments of Kotlin source, for the colours of a code block. It reads any text and
 * never fails. It is not a full scanner: for example, the template expressions of a string have the colour of the string.
 */
object KotlinTokens {
    private val keywords = setOf(
        "as", "by", "catch", "class", "companion", "data", "else", "false", "for", "fun", "if", "import", "in",
        "interface", "is", "null", "object", "override", "package", "private", "return", "throw", "true", "try", "val",
        "var", "when", "while",
    )

    /** The tokens of [source] that have a colour, in the order of the text. */
    fun of(source: String): List<Token> {
        val tokens = mutableListOf<Token>()
        var i = 0
        while (i < source.length) {
            val c = source[i]
            val end = when {
                source.startsWith("//", i) -> source.indexOf('\n', i).let { if (it < 0) source.length else it }.also { tokens += Token(TokenKind.COMMENT, i, it) }
                source.startsWith("/*", i) -> source.indexOf("*/", i + 2).let { if (it < 0) source.length else it + 2 }.also { tokens += Token(TokenKind.COMMENT, i, it) }
                source.startsWith("\"\"\"", i) -> source.indexOf("\"\"\"", i + 3).let { if (it < 0) source.length else it + 3 }.also { tokens += Token(TokenKind.STRING, i, it) }
                c == '"' || c == '\'' -> quotedEnd(source, i).also { tokens += Token(TokenKind.STRING, i, it) }
                c.isLetter() || c == '_' -> {
                    val wordEnd = (i until source.length).firstOrNull { !source[it].isLetterOrDigit() && source[it] != '_' } ?: source.length
                    if (source.substring(i, wordEnd) in keywords) tokens += Token(TokenKind.KEYWORD, i, wordEnd)
                    wordEnd
                }
                else -> i + 1
            }
            i = end
        }
        return tokens
    }

    /** The end of the string or the character that starts at [start], after its closing quote, or the end of its line. */
    private fun quotedEnd(source: String, start: Int): Int {
        val quote = source[start]
        var i = start + 1
        while (i < source.length && source[i] != quote && source[i] != '\n') i += if (source[i] == '\\') 2 else 1
        return minOf(i + 1, source.length)
    }
}
