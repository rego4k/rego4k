package rego4k.parser.grammar

/**
 * The tokens of a Rego source, for example to colour it in an editor. [of] reads any text, also a text that does not
 * parse: it never fails, and the tokens cover each character that is not whitespace, in the order of the text.
 *
 * ```
 * RegoTokens.of("allow if input.x == 1  # yes")
 * // VAR "allow", KEYWORD "if", VAR "input", PUNCTUATION ".", VAR "x", OPERATOR "==", NUMBER "1", COMMENT "# yes"
 * ```
 *
 * The tokens follow OPA's scanner, with one difference: a template string is more than one token. Its text parts are
 * [RegoTokenKind.STRING] tokens, and the tokens of each expression in `{` and `}` come between them.
 */
object RegoTokens {
    /** The tokens of [source]. */
    fun of(source: String): List<RegoToken> = Scanner(source).apply { code(0, nested = false) }.tokens
}

/** A token of the [kind] from [start] (inclusive) to [end] (exclusive) in its source. */
data class RegoToken(val kind: RegoTokenKind, val start: Int, val end: Int)

enum class RegoTokenKind {
    /** A keyword of Rego, for example `if`, `contains`, `some`, `true` and `null`. */
    KEYWORD,

    /** A string, a raw string, or a text part of a template string, with its quotes. */
    STRING,

    NUMBER,

    /** A comment, from its `#` to the end of its line. */
    COMMENT,

    /** A name: a var, a part of a ref, a rule or a builtin, for example `input`, `x` and `count`. */
    VAR,

    /** An operator, for example `:=`, `==`, `+` and `|`. */
    OPERATOR,

    /** Punctuation: `.`, `,`, `;`, `:` and the brackets. */
    PUNCTUATION,

    /** A character that no token of OPA can start with, for example `é` or `!` without `=`. */
    ILLEGAL,
}

/** The state of one scan: the [source], and the [tokens] until now. */
private class Scanner(private val source: String) {
    val tokens = ArrayList<RegoToken>()

    /**
     * Reads code from [from]. If the code is [nested] in a template string, it ends at the `}` that closes the
     * expression, and returns the offset of that `}`. Else it ends at the end of the source.
     */
    fun code(from: Int, nested: Boolean): Int {
        var i = from
        var depth = 0
        while (i < source.length) {
            val c = source[i]
            val next = source.getOrNull(i + 1)
            when {
                c == ' ' || c == '\t' || c == '\r' || c == '\n' -> i++
                nested && c == '}' && depth == 0 -> return i
                c == '#' -> i = add(RegoTokenKind.COMMENT, i, lineEnd(source, i))
                c == '"' -> i = add(RegoTokenKind.STRING, i, closingQuote(source, i + 1)?.plus(1) ?: lineEnd(source, i))
                c == '`' -> i = add(RegoTokenKind.STRING, i, source.indexOf('`', i + 1).let { if (it < 0) source.length else it + 1 })
                c == '$' && (next == '"' || next == '`') -> i = template(i)
                isIdentStart(c) -> {
                    val end = (i + 1 until source.length).firstOrNull { !isIdentPart(source[it]) } ?: source.length
                    val kind = if (source.substring(i, end) in RegoParser.KEYWORDS) RegoTokenKind.KEYWORD else RegoTokenKind.VAR
                    i = add(kind, i, end)
                }
                c in '0'..'9' -> i = add(RegoTokenKind.NUMBER, i, numberEnd(source, i))
                else -> {
                    val symbol = OPERATOR_TOKENS.firstOrNull { (symbol, _) -> source.startsWith(symbol, i) }?.first
                    if (symbol == "{") depth++
                    if (symbol == "}") depth--
                    i = when {
                        symbol == null -> add(RegoTokenKind.ILLEGAL, i, i + 1)
                        symbol in PUNCTUATION -> add(RegoTokenKind.PUNCTUATION, i, i + symbol.length)
                        else -> add(RegoTokenKind.OPERATOR, i, i + symbol.length)
                    }
                }
            }
        }
        return i
    }

    /**
     * Reads the template string at [start] (`$"` or `` $` ``), and returns the offset after it. Each text part is a
     * string token, and the code of each `{...}` gives its own tokens. `\{` is a part of the text.
     */
    private fun template(start: Int): Int {
        val close = source[start + 1]
        var part = start
        var i = start + 2
        while (i < source.length) {
            val c = source[i]
            when {
                c == close -> return add(RegoTokenKind.STRING, part, i + 1)
                c == '\n' && close == '"' -> return add(RegoTokenKind.STRING, part, i)
                c == '\\' && close == '"' -> i += 2
                c == '\\' && source.getOrNull(i + 1) == '{' -> i += 2
                c == '{' -> {
                    add(RegoTokenKind.STRING, part, i + 1)
                    val end = code(i + 1, nested = true)
                    if (end >= source.length) return end
                    part = end
                    i = end + 1
                }
                else -> i++
            }
        }
        return add(RegoTokenKind.STRING, part, source.length)
    }

    /** Adds the token from [start] to [end], and returns [end]. */
    private fun add(kind: RegoTokenKind, start: Int, end: Int): Int {
        val to = minOf(end, source.length)
        if (to > start) tokens += RegoToken(kind, start, to)
        return to
    }
}

private val PUNCTUATION = setOf(":", ".", ";", ",", "[", "]", "{", "}", "(", ")")
