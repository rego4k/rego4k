package rego4k.parser.grammar

import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.str

// The lexical level: whitespace, comments, tokens, keywords and identifiers.

/** As in OPA, an identifier starts with an ASCII letter or `_`. After the first character, it can have digits of any script. */
internal fun isIdentStart(c: Char) = c == '_' || c in 'a'..'z' || c in 'A'..'Z'
internal fun isIdentPart(c: Char) = isIdentStart(c) || c.isDigit()

/**
 * The error of OPA's scanner for the character at [i] of [s], or null if a token of OPA can start there.
 * For example, `é` is an illegal token, and a `$` without a string after it is an illegal `$` character.
 */
internal fun illegalCharacter(s: String, i: Int): String? {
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
internal fun scannerErrors(s: String, offset: Int): List<String> {
    illegalCharacter(s, offset)?.let { return listOf(it) }
    return when (s.getOrNull(offset)) {
        '"' -> scanString(s, offset).errors
        '`' -> if (s.indexOf('`', offset + 1) >= 0) emptyList() else listOf("non-terminated string")
        else -> numberErrors(s, offset)
    }
}

/** A string as OPA's scanner reads it: the offset after the string, and the errors of the scanner. */
internal class ScannedString(val end: Int, val errors: List<String>)

/**
 * Reads the string that starts with the `"` at [start] of [s], as OPA's `scanString` does. An escape that is not valid
 * is an error, and the scan continues at the character after the `\`. As in OPA, `\u` skips the `u` and 3 more
 * characters. A string without its closing `"` ends at the end of the line.
 */
internal fun scanString(s: String, start: Int): ScannedString {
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
internal fun Grammar.tokenAt(offset: Int): String? {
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
 * A template string is one token here. OPA reads it in more than one token.
 */
internal fun scannedToken(s: String, offset: Int): IntRange {
    var start = 0
    while (start < offset) {
        val end = tokenEnd(s, start)
        if (offset <= end) return start until end
        start = end
    }
    return 0 until tokenEnd(s, 0)
}

/** The end of the token of OPA's scanner that starts at [start] of [s]. */
private fun tokenEnd(s: String, start: Int): Int {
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
internal fun numberEnd(s: String, start: Int): Int = (start + 1 until s.length).firstOrNull { i ->
    val d = s[i]
    !(d in '0'..'9' || d == '.' || d == 'e' || d == 'E' || ((d == '+' || d == '-') && s[i - 1] in "eE"))
} ?: s.length

/** The offset of the `"` that closes a string whose text starts at [i], or null if the line ends before it. */
internal fun closingQuote(s: String, i: Int): Int? {
    var j = i
    while (j < s.length && s[j] != '"' && s[j] != '\n') j += if (s[j] == '\\') 2 else 1
    return j.takeIf { it < s.length && s[it] == '"' }
}

/** The offset of the end of the line at [i]. */
internal fun lineEnd(s: String, i: Int): Int = s.indexOf('\n', i).let { if (it < 0) s.length else it }

/** The operators and the punctuation of OPA's scanner, with their names. A longer symbol comes before its prefix. */
internal val OPERATOR_TOKENS = listOf(
    ":=" to "assign", "==" to "equal", "!=" to "neq", ">=" to "gte", "<=" to "lte",
    ":" to ":", "=" to "eq", ">" to "gt", "<" to "lt", "+" to "plus", "-" to "minus", "*" to "mul", "/" to "div",
    "%" to "rem", "&" to "and", "|" to "or", "." to ".", ";" to ";", "," to ",",
    "[" to "[", "]" to "]", "{" to "{", "}" to "}", "(" to "(", ")" to ")",
)

/** Whitespace and comments on the same line. This never includes a newline. */
internal val Grammar.lineSpace: Parser<Unit> by parser { spaceParser(newlines = false) }

/** Any whitespace and comments, including newlines. */
internal val Grammar.space: Parser<Unit> by parser { spaceParser(newlines = true) }

/** Whitespace and comments. The parser keeps each comment in [Grammar.comments]. */
private fun Grammar.spaceParser(newlines: Boolean): Parser<Unit> = Parser { input ->
    var i = input.offset
    val s = input.value
    while (i < s.length) {
        val c = s[i]
        if (c == ' ' || c == '\t' || c == '\r' || (newlines && c == '\n')) i++
        else if (c == '#') {
            val start = i
            while (i < s.length && s[i] != '\n') i++
            comments[start] = i
        } else break
    }
    Output(Unit, input.copy(offset = i))
}

/** The text [s]. If it is not there, the error message says that the parser expected it. */
internal fun Grammar.token(s: String): Parser<String> {
    val p = str(s)
    return Parser { input -> p.parse(input) ?: fail(input, "'$s'") }
}

/**
 * The keyword [word], with no identifier character after it.
 * At the start of an expression or a rule head, a word before `.identifier` or `[` is not a keyword, but the head of a
 * ref (`not.foo` and `not["foo"]`, see [identifier]).
 */
internal fun Grammar.keyword(word: String): Parser<String> = Parser { input ->
    val s = input.value
    val end = input.offset + word.length
    if (s.startsWith(word, input.offset) && (end >= s.length || !isIdentPart(s[end])) && !(refSuffixAt(s, end) && isKeywordRefStart(input.offset)))
        Output(word, input.copy(offset = end))
    else fail(input, "'$word'")
}

/** True if a suffix that makes a keyword the head of a ref starts at [i]: `.identifier` or `[`. */
private fun refSuffixAt(s: String, i: Int) = (i + 1 < s.length && s[i] == '.' && isIdentStart(s[i + 1])) || s.getOrNull(i) == '['

internal fun Grammar.isReserved(name: String) = name in RegoParser.KEYWORDS || (logicOps && (name == "and" || name == "or"))

/** Any word, keywords included. Refs, packages and imports allow keywords after a `.`. */
internal val Grammar.anyWord: Parser<String> by parser {
    Parser { input ->
        val end = wordEnd(input.value, input.offset) ?: return@Parser fail(input, "identifier")
        Output(input.value.substring(input.offset, end), input.copy(offset = end))
    }
}

/** The key after the `.` of a ref: any word. If no word comes there, OPA's note is `expected identifier`. */
internal val Grammar.dotKey: Parser<String> by parser {
    Parser { input -> anyWord.parse(input) ?: null.also { note(input.offset, "expected identifier") } }
}

/** The `]` after the key of a ref. If another token comes there, OPA's note is `expected [`: OPA names the other bracket. */
internal val Grammar.keyEnd: Parser<String> by parser {
    val end = token("]")
    Parser { input -> end.parse(input) ?: null.also { note(input.offset, "expected [") } }
}

/**
 * A name that is not a reserved word. As in OPA:
 * - `contains` is a keyword only in a rule head. Thus it is a name here. The rule parsers reject a rule with the name `contains`.
 * - A keyword can start a ref at the start of an expression or a rule head (`not.foo`, `if["a"]`), but not in other places.
 * - `and(` and `or(` are calls of the builtins `and` and `or`, also if the module enables the keywords `and` and `or`.
 */
internal val Grammar.identifier: Parser<String> by parser {
    Parser { input ->
        val s = input.value
        val end = wordEnd(s, input.offset) ?: return@Parser fail(input, "identifier")
        val name = s.substring(input.offset, end)
        val keywordRef = refSuffixAt(s, end) && isKeywordRefStart(input.offset)
        val logicCall = (name == "and" || name == "or") && s.getOrNull(end) == '('
        if (isReserved(name) && name != "contains" && !keywordRef && !logicCall) fail(input, "identifier")
        else Output(name, input.copy(offset = end))
    }
}

/** The end of the word that starts at [start], or null if no word starts there. */
private fun wordEnd(s: String, start: Int): Int? {
    if (start >= s.length || !isIdentStart(s[start])) return null
    var i = start + 1
    while (i < s.length && isIdentPart(s[i])) i++
    return i
}

/** Reads the escape sequence after a `\` at [i] into [sb]. Returns the offset after the sequence. */
internal fun Grammar.readEscape(s: String, i: Int, sb: StringBuilder): Int {
    when (val c = s[i]) {
        '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/')
        'b' -> sb.append('\b'); 'f' -> sb.append('\u000c'); 'n' -> sb.append('\n')
        'r' -> sb.append('\r'); 't' -> sb.append('\t')
        'u' -> return try {
            rego4k.encodings.JsonReader.readUnicodeEscape(s, i + 1, sb)
        } catch (e: rego4k.encodings.JsonReader.JsonError) {
            throw error(i, "invalid unicode escape")
        }
        else -> throw error(i, "illegal escape sequence '\\$c'")
    }
    return i + 1
}

/**
 * Zero or more [item]s with commas between them, before the token [end]. A comma after the last item is allowed.
 * If a token that is not a comma or [end] comes after an item, the note of OPA is `expected "," or "]"`. After the first
 * item, OPA's note can be a different [firstNote], for example `non-terminated set`.
 */
internal fun <T> Grammar.commaList(item: Parser<T>, end: String, firstNote: String = "expected \",\" or \"$end\""): Parser<List<T>> = Parser { input ->
    val out = mutableListOf<T>()
    val first = item.parse(input) ?: return@Parser Output(out, input)
    out += first.payload
    var cur = first.nextInput
    while (true) {
        val comma = inOrder(space, char(','), space).parse(cur)
        if (comma == null) {
            val at = space.parse(cur)!!.nextInput.offset
            if (!src.startsWith(end, at)) note(at, if (out.size == 1) firstNote else "expected \",\" or \"$end\"")
            break
        }
        val next = item.parse(comma.nextInput)
        if (next == null) { cur = comma.nextInput; break }
        out += next.payload
        cur = next.nextInput
    }
    Output(out, cur)
}
