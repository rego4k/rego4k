package rego4k.stdlib.globs

/**
 * The lexer of a glob pattern. It is a port of `syntax/lexer.go` of gobwas/glob v1.1.0, the glob library of OPA.
 * It reads runes (code points). [offset] gives the position in UTF-8 bytes, as Go does.
 *
 * Between `[` and `]`, the lexer gives either a [Type.TEXT] (a set of runes) or a [Type.RANGE_LO], [Type.RANGE_BETWEEN],
 * [Type.RANGE_HI] triple, possibly after a [Type.NOT]. After an error, [next] always gives that error.
 */
internal class GlobLexer(pattern: String) {
    enum class Type { EOF, ERROR, TEXT, ANY, SUPER, SINGLE, NOT, TERM_SEPARATOR, RANGE_OPEN, RANGE_CLOSE, RANGE_LO, RANGE_HI, RANGE_BETWEEN, TERMS_OPEN, TERMS_CLOSE }

    /** A token. [data] is the error message for [Type.ERROR], and the runes with the escapes resolved for [Type.TEXT]. */
    class Token(val type: Type, val data: String)

    private val runes = pattern.codePoints().toArray()
    private var pos = 0
    private var lastSize = 0
    private var error: String? = null
    private val tokens = ArrayDeque<Token>()
    private var termsLevel = 0

    /** The position in UTF-8 bytes after the last token. */
    val offset: Int get() = String(runes, 0, pos).toByteArray(Charsets.UTF_8).size

    fun next(): Token {
        error?.let { return Token(Type.ERROR, it) }
        tokens.removeFirstOrNull()?.let { return it }
        fetchItem()
        return next()
    }

    private fun peek(): Int = if (pos == runes.size) EOF else runes[pos]

    private fun read(): Int = peek().also { lastSize = if (it == EOF) 0 else 1; pos += lastSize }

    private fun unread() {
        pos -= lastSize
    }

    private fun push(type: Type, data: String) = tokens.addLast(Token(type, data))

    private fun fetchItem() {
        val r = read()
        when {
            r == EOF -> push(Type.EOF, "")
            r == '{'.code -> { termsLevel++; push(Type.TERMS_OPEN, "{") }
            r == ','.code && termsLevel > 0 -> push(Type.TERM_SEPARATOR, ",")
            r == '}'.code && termsLevel > 0 -> { push(Type.TERMS_CLOSE, "}"); termsLevel-- }
            r == '['.code -> { push(Type.RANGE_OPEN, "["); fetchRange() }
            r == '?'.code -> push(Type.SINGLE, "?")
            r == '*'.code -> if (read() == '*'.code) push(Type.SUPER, "**") else { unread(); push(Type.ANY, "*") }
            else -> {
                unread()
                fetchText(if (termsLevel > 0) IN_TERMS_BREAKERS else IN_TEXT_BREAKERS)
            }
        }
    }

    private fun fetchRange() {
        var wantHi = false
        var wantClose = false
        var seenNot = false
        while (true) {
            val r = read()
            if (r == EOF) {
                error = "unexpected end of input"
                return
            }
            if (wantClose) {
                if (r != ']'.code) error = "expected close range character" else push(Type.RANGE_CLOSE, "]")
                return
            }
            if (wantHi) {
                push(Type.RANGE_HI, string(r))
                wantClose = true
                continue
            }
            if (!seenNot && r == '!'.code) {
                push(Type.NOT, "!")
                seenNot = true
                continue
            }
            if (peek() == '-'.code) {
                pos++
                push(Type.RANGE_LO, string(r))
                push(Type.RANGE_BETWEEN, "-")
                wantHi = true
                continue
            }
            unread()
            fetchText(setOf(']'.code))
            wantClose = true
        }
    }

    private fun fetchText(breakers: Set<Int>) {
        val data = StringBuilder()
        var escaped = false
        while (true) {
            val r = read()
            if (r == EOF) {
                if (escaped) error = "trailing backslash"
                break
            }
            if (!escaped) {
                if (r == '\\'.code) {
                    escaped = true
                    continue
                }
                if (r in breakers) {
                    unread()
                    break
                }
            }
            escaped = false
            data.appendCodePoint(r)
        }
        if (data.isNotEmpty()) push(Type.TEXT, data.toString())
    }

    private companion object {
        const val EOF = -1
        val IN_TEXT_BREAKERS = setOf('?'.code, '*'.code, '['.code, '{'.code)
        val IN_TERMS_BREAKERS = IN_TEXT_BREAKERS + setOf('}'.code, ','.code)

        fun string(r: Int) = String(Character.toChars(r))
    }
}
