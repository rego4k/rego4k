package rego4k.fuzz.generation.layout

/** A token of Rego text, with the [space] before it. */
internal data class Token(val space: String, val text: String)

/**
 * Splits Rego [text] into tokens. A string, a raw string and a template string are each one token.
 * The text must not end with a space.
 */
internal fun tokens(text: String): List<Token> {
    val tokens = mutableListOf<Token>()
    var i = 0
    while (i < text.length) {
        val start = i
        while (text[i].isWhitespace()) i++
        val end = end(text, i)
        tokens += Token(text.substring(start, i), text.substring(i, end))
        i = end
    }
    return tokens
}

/** The end of the token that starts at [i]. */
private fun end(text: String, i: Int): Int = when {
    text[i] == '"' -> stringEnd(text, i + 1)
    text[i] == '`' -> text.indexOf('`', i + 1) + 1
    text.startsWith("$\"", i) -> templateEnd(text, i + 2)
    else -> SIMPLE.matchAt(text, i)!!.range.last + 1
}

/** An identifier, a number, an operator of two characters, or one other character. */
private val SIMPLE = Regex("""[A-Za-z_][A-Za-z0-9_]*|\d+(\.\d+)?([eE][+-]?\d+)?|:=|==|!=|<=|>=|.""")

/** The end of a string whose text starts at [start]. */
private fun stringEnd(text: String, start: Int): Int {
    var i = start
    while (text[i] != '"') i += if (text[i] == '\\') 2 else 1
    return i + 1
}

/** The end of a template string whose text starts at [start]. The text can have terms in braces, for example `$"a{x}"`. */
private fun templateEnd(text: String, start: Int): Int {
    var i = start
    while (text[i] != '"') i = when (text[i]) {
        '\\' -> i + 2
        '{' -> templateTermEnd(text, i + 1)
        else -> i + 1
    }
    return i + 1
}

/** The end of the `}` that closes the term of a template string. The term starts at [start]. */
private fun templateTermEnd(text: String, start: Int): Int {
    var depth = 0
    var i = start
    while (true) {
        while (text[i].isWhitespace()) i++
        when (text[i]) {
            '{' -> depth++
            '}' -> if (depth == 0) return i + 1 else depth--
        }
        i = end(text, i)
    }
}
