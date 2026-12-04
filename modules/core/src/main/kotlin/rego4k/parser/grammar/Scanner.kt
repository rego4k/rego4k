package rego4k.parser.grammar

import rego4k.optins.Rego4kVolatile

// OPA's scanner: its tokens, its illegal characters and its errors. The parsers use it to give OPA's errors.

/** As in OPA, an identifier starts with an ASCII letter or `_`. After the first character, it can have digits of any script. */
@Rego4kVolatile fun isIdentStart(c: Char) = c == '_' || c in 'a'..'z' || c in 'A'..'Z'
@Rego4kVolatile fun isIdentPart(c: Char) = isIdentStart(c) || c.isDigit()

/**
 * The error of OPA's scanner for the character at [i] of [s], or null if a token of OPA can start there.
 * For example, `é` is an illegal token, and a `$` without a string after it is an illegal `$` character.
 */
@Rego4kVolatile fun illegalCharacter(s: String, i: Int): String? {
    if (i >= s.length) return null
    val next = s.getOrNull(i + 1)
    return when (val c = s[i]) {
        '!' -> if (next == '=') null else "illegal ! character"
        '$' -> if (next == '"' || next == '`') null else "illegal $ character"
        '\u00a0' -> "illegal non-breaking space character, use a regular space instead"
        else -> if (isIdentStart(c) || c in '0'..'9' || c in " \t\r\n#\"`[]{}(),:+-*/%&|=<>;.") null else "illegal token"
    }
}

/**
 * The errors of OPA's scanner for the token at [offset] of [s]: an illegal character ([illegalCharacter]), a string
 * without its closing quote, or the errors of a number ([numberErrors]).
 */
@Rego4kVolatile fun scannerErrors(s: String, offset: Int): List<String> {
    illegalCharacter(s, offset)?.let { return listOf(it) }
    return when (s.getOrNull(offset)) {
        '"' -> scanString(s, offset).errors
        '`' -> if (s.indexOf('`', offset + 1) >= 0) emptyList() else listOf("non-terminated string")
        else -> numberErrors(s, offset)
    }
}

/** A string as OPA's scanner reads it: the offset after the string, and the errors of the scanner. */
@Rego4kVolatile class ScannedString(val end: Int, val errors: List<String>)

/**
 * Reads the string that starts with the `"` at [start] of [s], as OPA's `scanString` does. An escape that is not valid
 * is an error, and the scan continues at the character after the `\`. As in OPA, `\u` skips the `u` and 3 more
 * characters. A string without its closing `"` ends at the end of the line.
 */
@Rego4kVolatile fun scanString(s: String, start: Int): ScannedString {
    val errors = mutableListOf<String>()
    var i = start + 1
    while (true) {
        if (i >= s.length || s[i] == '\n') {
            errors += "non-terminated string"
            break
        }
        val c = s[i++]
        if (c == '"') break
        if (c == '\\') when (s.getOrNull(i)) {
            '\\', '"', '/', 'b', 'f', 'n', 'r', 't' -> i++
            'u' -> i += 4
            else -> errors += "illegal escape sequence"
        }
    }
    return ScannedString(minOf(i, s.length), errors)
}

/**
 * The errors of OPA's scanner for a number at [offset] of [s], as `scanNumber` gives them: no digit after the `.`, no
 * digit in the exponent, and a letter after the number. A number of the scanner starts with a digit.
 */
private fun numberErrors(s: String, offset: Int): List<String> {
    fun isDecimal(i: Int) = s.getOrNull(i)?.let { it in '0'..'9' } == true
    if (!isDecimal(offset)) return emptyList()
    var i = offset
    fun digits(): Boolean = isDecimal(i).also { while (isDecimal(i)) i++ }
    val errors = mutableListOf<String>()
    digits()
    if (s.getOrNull(i) == '.') {
        i++
        if (!digits()) errors += "expected fraction"
    }
    if (s.getOrNull(i) == 'e' || s.getOrNull(i) == 'E') {
        i++
        if (s.getOrNull(i) == '+' || s.getOrNull(i) == '-') i++
        if (!digits()) errors += "expected exponent"
    }
    if (s.getOrNull(i)?.let(::isIdentStart) == true) errors += "illegal number format"
    return errors
}

/**
 * The token of OPA's scanner at [offset], as OPA's parser names it in the error "unexpected ... token", for example
 * `assign token`, `identifier token` or `if keyword`. Null for a template string, which OPA reads in more than one token.
 */
@Rego4kVolatile fun Grammar.tokenAt(offset: Int): String? {
    if (offset >= src.length) return "eof token"
    val c = src[offset]
    val word = anyWord.parse(parser4k.Input(src, offset))?.payload
    return when {
        word != null -> if (isReserved(word)) "$word keyword" else "identifier token"
        c in '0'..'9' -> "number token"
        c == '"' || c == '`' -> "string token"
        else -> OPERATOR_TOKENS.firstOrNull { (symbol, _) -> src.startsWith(symbol, offset) }?.let { (_, name) -> "$name token" }
    }
}

/**
 * The token of OPA's scanner that reads the character at [offset] of [s], from its start to its end (exclusive).
 * The scanner reads one character after each token. Thus this is the token that holds the character before [offset].
 * Each whitespace character is a token. The scanner reads the first character before the first token.
 *
 * OPA reads a template string in parts: each part ends at a `{` or at the closing quote. Between two parts, the scanner
 * reads the tokens of an expression, until the `}` that closes it. The function keeps a stack of the template strings
 * that are open, with the depth of the braces in the expression of each.
 *
 * ```rego
 * $"a{"}"}b"        # the tokens: $"a{   "}"   }   b"
 * ```
 */
@Rego4kVolatile fun scannedToken(s: String, offset: Int): IntRange {
    val templates = ArrayDeque<TemplateScan>()
    var continued: TemplateScan? = null
    var start = 0
    while (start < offset) {
        val c = s[start]
        val part = continued
        continued = null
        val end = when {
            part != null -> templatePartEnd(s, start, part).also { if (!part.open) templates.removeLast() }
            c == '$' && (s.getOrNull(start + 1) == '"' || s.getOrNull(start + 1) == '`') ->
                TemplateScan(s[start + 1] == '`').let { t -> templatePartEnd(s, start + 2, t).also { if (t.open) templates.addLast(t) } }
            else -> tokenEnd(s, start).also {
                templates.lastOrNull()?.let { t ->
                    when {
                        c == '{' -> t.depth++
                        c == '}' && t.depth > 0 -> t.depth--
                        c == '}' -> continued = t
                    }
                }
            }
        }
        if (offset <= end) return start until end
        start = end
    }
    return 0 until tokenEnd(s, 0)
}

/** A template string that [scannedToken] reads: [raw] for a template string in backticks. */
private class TemplateScan(val raw: Boolean) {
    /** True if the last part ends at a `{`, so that an expression follows it. */
    var open = false

    /** The number of `{` in the current expression that no `}` closes yet. */
    var depth = 0
}

/**
 * The end of a part of the template string [t] that starts at [i] of [s], as OPA's scanner reads it
 * (`scanTemplateString`, `scanRawTemplateString`). Sets [TemplateScan.open] if the part ends at a `{`.
 */
private fun templatePartEnd(s: String, i: Int, t: TemplateScan): Int {
    var j = i
    t.open = false
    while (j < s.length && (t.raw || s[j] != '\n')) {
        val c = s[j++]
        val next = s.getOrNull(j)
        when {
            c == (if (t.raw) '`' else '"') -> return j
            c == '{' -> return j.also { t.open = true }
            c == '\\' && next == '{' -> j++
            c == '\\' && !t.raw && next != null && next in "\\\"/bfnrt" -> j++
            c == '\\' && !t.raw && next == 'u' -> j += 4
        }
    }
    return minOf(j, s.length)
}

/** The end of the token of OPA's scanner that starts at [start] of [s]. */
@Rego4kVolatile fun tokenEnd(s: String, start: Int): Int {
    val c = s[start]
    val next = s.getOrNull(start + 1)
    fun after(i: Int) = minOf(i + 1, s.length)
    return when {
        c == '#' -> s.indexOf('\n', start).let { if (it < 0) s.length else it }
        c == '`' -> after(s.indexOf('`', start + 1).let { if (it < 0) s.length else it })
        c == '$' && next == '`' -> after(s.indexOf('`', start + 2).let { if (it < 0) s.length else it })
        c == '"' -> scanString(s, start).end
        c == '$' && next == '"' -> closingQuote(s, start + 2)?.let { it + 1 } ?: lineEnd(s, start)
        isIdentStart(c) -> (start + 1 until s.length).firstOrNull { !isIdentPart(s[it]) } ?: s.length
        c in '0'..'9' -> numberEnd(s, start)
        else -> start + (OPERATOR_TOKENS.firstOrNull { (symbol, _) -> s.startsWith(symbol, start) }?.first?.length ?: 1)
    }
}

/** The end of the number at [start] of [s]: its digits, its fraction and its exponent, as OPA's scanner reads them. */
@Rego4kVolatile fun numberEnd(s: String, start: Int): Int = (start + 1 until s.length).firstOrNull { i ->
    val d = s[i]
    !(d in '0'..'9' || d == '.' || d == 'e' || d == 'E' || ((d == '+' || d == '-') && s[i - 1] in "eE"))
} ?: s.length

/** The offset of the `"` that closes a string whose text starts at [i], or null if the line ends before it. */
@Rego4kVolatile fun closingQuote(s: String, i: Int): Int? {
    var j = i
    while (j < s.length && s[j] != '"' && s[j] != '\n') j += if (s[j] == '\\') 2 else 1
    return j.takeIf { it < s.length && s[it] == '"' }
}

/** The offset of the end of the line at [i]. */
@Rego4kVolatile fun lineEnd(s: String, i: Int): Int = s.indexOf('\n', i).let { if (it < 0) s.length else it }

/** The operators and the punctuation of OPA's scanner, with their names. A longer symbol comes before its prefix. */
@Rego4kVolatile val OPERATOR_TOKENS = listOf(
    ":=" to "assign", "==" to "equal", "!=" to "neq", ">=" to "gte", "<=" to "lte",
    ":" to ":", "=" to "eq", ">" to "gt", "<" to "lt", "+" to "plus", "-" to "minus", "*" to "mul", "/" to "div",
    "%" to "rem", "&" to "and", "|" to "or", "." to ".", ";" to ";", "," to ",",
    "[" to "[", "]" to "]", "{" to "{", "}" to "}", "(" to "(", ")" to ")",
)
