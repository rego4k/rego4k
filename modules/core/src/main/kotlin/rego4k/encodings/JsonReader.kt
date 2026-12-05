package rego4k.encodings

import java.math.BigDecimal
import java.math.BigInteger
import rego4k.values.*

/**
 * Reads JSON text into a [Value], with the same results as Go's `encoding/json` gives in OPA.
 *
 * Use this reader for JSON text that a policy reads: `json.unmarshal`, `json.is_valid`, JWT headers and payloads,
 * `http.send` response bodies, and the schemas of `json.match_schema`. The results of these builtins must be the same
 * as in OPA, and they must not change with the JSON library of the application. Thus this reader does not use a JSON
 * library. The application's JSON library has a different job: it reads and writes the documents (input, data,
 * results) at the edge of the application, and the `rego4k-http4k-json` module converts its nodes to [Value]s and back.
 *
 * The differences from a general JSON library:
 * - **Numbers stay exact.** A number becomes a [Num] with a `BigDecimal`, as OPA keeps the JSON text of a number.
 *   Some libraries change numbers to `Double` (Moshi does this for all numbers). If OPA cannot evaluate a number
 *   (`ast.NumberChecked`), for example `1e40000`, the reader rejects it, as OPA does.
 * - **The error messages are Go's**, from the decoder of Go 1.27 (`encoding/json/jsontext`). For example
 *   `invalid character 'x' after object key` and `unexpected end of JSON input`. Builtins show these messages in their
 *   errors. [parse], [unmarshal], [isValid] and [parseFirst] read the text as different functions of Go and OPA do.
 * - **Strings are valid Unicode.** An unpaired surrogate (in an escape such as `\ud800`, or in the text) becomes
 *   U+FFFD, because a Go string cannot hold it. [sanitize] does the same for strings that come from other sources.
 *
 * The constructor is private, because a reader reads one text one time. The functions of the companion make a reader
 * for each text, and the members of a reader are private.
 */
class JsonReader private constructor(private val s: String, private val invalidBytes: Map<Int, Int> = emptyMap()) {
    private var i = 0

    /**
     * The error of the first number that OPA cannot evaluate (`ast.NumberChecked`), or null. Go reads the syntax of
     * the whole value before OPA examines the numbers, so the reader throws this error after the value.
     */
    private var numberError: String? = null

    class JsonError(msg: String) : Exception(msg)

    /** The first value. Before it, the text can have only whitespace. Empty text gives Go's `EOF`. */
    private fun first(): Value {
        ws()
        if (i >= s.length) throw JsonError("EOF")
        return value()
    }

    /** One value, with only whitespace after it ([parse]). */
    private fun parsed(): Value {
        val v = try { first() } catch (e: JsonError) { throw if (e.message == "EOF") unexpectedEnd() else e }
        ws()
        if (i < s.length) throw invalidCharacter("after top-level value")
        return checked(v)
    }

    /** Throws the [numberError] if there is one. Returns [v]. */
    private fun checked(v: Value): Value = numberError?.let { throw JsonError(it) } ?: v

    private fun ws() { while (i < s.length && s[i] in " \t\r\n") i++ }

    /** An array or an object that the reader has started: its elements so far, and the key of the next member of an object. */
    private class Collection(val isObject: Boolean) {
        val items = ArrayList<Value>()
        val members = ArrayList<Pair<Value, Value>>()
        var key = ""

        fun add(v: Value) { if (isObject) members += Str(key) to v else items += v }
        fun value(): Value = if (isObject) Obj(members) else Arr(items)
    }

    /**
     * Reads a value. The function uses a loop and a stack of the collections that it has started, not recursion.
     * Thus a value can have any depth of nesting. OPA rejects a depth of more than 10000, and rego4k accepts it.
     */
    private fun value(): Value {
        val open = ArrayList<Collection>()
        while (true) {
            if (i >= s.length) throw unexpectedEnd()
            var v: Value = when (val c = s[i]) {
                '{', '[' -> {
                    i++; ws()
                    if (peek(if (c == '{') '}' else ']')) { i++; if (c == '{') Obj.EMPTY else Arr.EMPTY }
                    else {
                        open += Collection(c == '{').also { if (it.isObject) key(it) }
                        continue
                    }
                }
                '"' -> Str(string())
                't' -> { literal("true"); Bool.TRUE }
                'f' -> { literal("false"); Bool.FALSE }
                'n' -> { literal("null"); Null }
                else -> if (c == '-' || c in '0'..'9') number() else throw invalidCharacter("looking for beginning of value")
            }
            // Add the value to its collection. Close each collection that ends after it.
            while (true) {
                val top = open.lastOrNull() ?: return v
                top.add(v)
                ws()
                if (peek(',')) {
                    i++; ws()
                    if (top.isObject) key(top)
                    break
                }
                if (!peek(if (top.isObject) '}' else ']')) throw invalidCharacter(if (top.isObject) "after object key:value pair" else "after array element")
                i++
                v = open.removeLast().value()
            }
        }
    }

    /** Reads the key of the next member of the object [o], and the colon after the key. */
    private fun key(o: Collection) {
        ws()
        if (!peek('"')) throw invalidCharacter("looking for beginning of object key string")
        o.key = string()
        ws()
        if (!peek(':')) throw invalidCharacter("after object key")
        i++; ws()
    }

    /**
     * Reads the token after the first value, as Go's `json.Decoder.Token` does. Returns the text that `fmt` gives the
     * token for `%s`: the delimiter `[` or `{`, the content of a string, or the text of a number. Go's `fmt` writes
     * `%!s(bool=true)` for a boolean. A `null` gives null, because `Token` gives nil for it.
     */
    private fun token(): String? = when (val c = s[i]) {
        '[', '{' -> c.toString()
        '"' -> string()
        't' -> { literal("true"); "%!s(bool=true)" }
        'f' -> { literal("false"); "%!s(bool=false)" }
        'n' -> { literal("null"); null }
        else -> if (c == '-' || c in '0'..'9') numberText() else throw invalidCharacter("looking for beginning of value")
    }

    private fun peek(c: Char) = i < s.length && s[i] == c

    /** Go's `unexpected end of JSON input`, or an invalid character at [i] with the [where] of Go's message. */
    private fun invalidCharacter(where: String): JsonError = when {
        i >= s.length -> unexpectedEnd()
        i in invalidBytes -> JsonError("invalid character '\\x${"%02x".format(invalidBytes.getValue(i))}' $where")
        else -> JsonError("invalid character ${quoteRune(s.codePointAt(i))} $where")
    }

    private fun literal(w: String) {
        for (k in w.indices) {
            if (i >= s.length) throw unexpectedEnd()
            if (s[i] != w[k]) throw invalidCharacter("in literal $w (expecting '${w[k]}')")
            i++
        }
    }

    private fun number(): Value {
        val text = numberText()
        val d = text.toBigDecimalOrNull()
        if (numberError == null) numberError = numberCheck(text, d)
        return Num(d ?: BigDecimal.ZERO, text) // If d is null, the numberError holds an error.
    }

    private fun numberText(): String {
        val start = i
        fun digits() {
            if (i >= s.length) throw unexpectedEnd()
            if (s[i] !in '0'..'9') throw invalidCharacter("in numeric literal")
            while (i < s.length && s[i] in '0'..'9') i++
        }
        if (peek('-')) i++
        if (peek('0')) i++ else digits()
        if (peek('.')) { i++; digits() }
        if (peek('e') || peek('E')) { i++; if (peek('+') || peek('-')) i++; digits() }
        return s.substring(start, i)
    }

    private fun string(): String {
        i++ // the quote
        val sb = StringBuilder()
        while (true) {
            if (i >= s.length) throw unexpectedEnd()
            val c = s[i]
            when {
                c == '"' -> { i++; return sb.toString() }
                c == '\\' -> escape(sb)
                c < ' ' -> throw invalidCharacter("in string")
                else -> { sb.append(c); i++ }
            }
        }
    }

    /** Reads the escape at [i] into [sb], with the messages of Go's `jsonwire.ConsumeString`. */
    private fun escape(sb: StringBuilder) {
        if (i + 1 >= s.length) throw unexpectedEnd()
        when (s[i + 1]) {
            '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/')
            'b' -> sb.append('\b'); 'f' -> sb.append('\u000c'); 'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t')
            'u' -> {
                if (i + 6 <= s.length && (i + 2 until i + 6).all { isHexDigit(s[it]) }) { i = readUnicodeEscape(s, i + 2, sb); return }
                // Go counts bytes. If fewer than 6 bytes are left and they start an escape, the text is truncated.
                val rest = s.substring(i).toByteArray()
                if (rest.size < 6 && (2 until rest.size).all { isHexDigit(rest[it].toInt().toChar()) }) throw unexpectedEnd()
                throw invalidEscape(rest.copyOf(minOf(6, rest.size)))
            }
            else -> throw invalidEscape(s.substring(i, minOf(i + 3, s.length)).toByteArray().copyOf(2))
        }
        i += 2
    }

    companion object {
        /**
         * Reads [s] as Go's `json.Unmarshal` does: one value, with only whitespace after it. A number that OPA cannot
         * evaluate is an error. Use it for documents, for example a data file of a bundle.
         */
        @JvmStatic
        fun parse(s: String): Value = JsonReader(s).parsed()

        /** As [parse] of the text of [s]. A message shows a byte that is not UTF-8 as Go does, for example `'\xff'`. */
        @JvmStatic
        fun parse(s: Str): Value = of(s).parsed()

        /**
         * Reads the text of [text] as OPA's `util.UnmarshalJSON` does, for `json.unmarshal`. A message shows a byte that is
         * not UTF-8 as Go does, for example `'\xff'`. Go's `json.Decoder` reads the first value.
         * Then OPA reads one more token: any token except `null` is an error. Thus `1 null x` gives 1.
         */
        @JvmStatic
        fun unmarshal(text: Str): Value = of(text).run {
            val v = try { first() } catch (e: JsonError) { throw if (e.message == UNEXPECTED_END) JsonError("unexpected EOF") else e }
            checked(v)
            ws()
            if (i < s.length) {
                val token = try { token() } catch (e: JsonError) { throw if (e.message == UNEXPECTED_END) JsonError("unexpected EOF") else e }
                if (token != null) throw JsonError("error: invalid character '$token' after top-level value")
            }
            v
        }

        /** Go's `json.Valid`: [s] has one value, with only whitespace after it. Go does not examine the numbers. */
        @JvmStatic
        fun isValid(s: String): Boolean = try {
            JsonReader(s).run { first(); ws(); i == s.length }
        } catch (e: JsonError) {
            false
        }

        /** The first JSON value in [s]. As in Go's `json.Decoder.Decode`, the text after the value has no effect. */
        @JvmStatic
        fun parseFirst(s: String): Value = JsonReader(s).run { checked(first()) }

        /** As [parseFirst] of the text of [s]. A message shows a byte that is not UTF-8 as Go does, for example `'\xff'`. */
        @JvmStatic
        fun parseFirst(s: Str): Value = of(s).run { checked(first()) }

        /**
         * A reader of the text of [s]. Go reads each byte that is not UTF-8 in a string as U+FFFD, as the text has it.
         * Outside a string, Go's message shows the byte, so the reader keeps the byte of each such U+FFFD of the text.
         */
        private fun of(s: Str): JsonReader {
            val invalidBytes = HashMap<Int, Int>()
            var at = 0 // the index in the text
            s.forEachRune(onRune = { at += Character.charCount(it) }, onInvalidByte = { invalidBytes[at] = it; at++ })
            return JsonReader(s.value, invalidBytes)
        }

        private const val UNEXPECTED_END = "unexpected end of JSON input"
        private fun unexpectedEnd() = JsonError(UNEXPECTED_END)

        /** OPA limits the binary exponent of a number to 100000 (`maxNumberExp`). */
        private val MAX_NUMBER by lazy { BigDecimal(BigInteger.TWO.pow(100_000)) }
        private val MIN_NUMBER by lazy { BigDecimal(BigInteger.valueOf(5).pow(100_001), 100_001) } // 2^-100001

        /**
         * The error of OPA's `ast.NumberChecked` for the number [text] with the value [d], or null. OPA examines only a
         * number with an exponent. If Go's `big.Float` cannot read it, or its absolute value is not between 2^-100001
         * and 2^100000, OPA cannot evaluate it.
         */
        private fun numberCheck(text: String, d: BigDecimal?): String? {
            if (text.none { it == 'e' || it == 'E' }) return null
            if (d == null) return "invalid number: invalid float"
            val exponent = d.precision() - d.scale() - 1 // 10^exponent <= |d| < 10^(exponent + 1)
            if (d.signum() == 0 || exponent in -30_103..30_101) return null
            return if (d.abs() >= MAX_NUMBER || d.abs() < MIN_NUMBER) "invalid number: number too big" else null
        }

        private fun isHexDigit(c: Char) = c in '0'..'9' || c in 'a'..'f' || c in 'A'..'F'

        /** Go's `strconv.QuoteRune`, as Go's JSON messages quote a character. */
        private fun quoteRune(c: Int): String = when (c) {
            '\''.code -> "'\\''"
            '"'.code -> "'\"'"
            else -> "'" + RegoText.quote(String(Character.toChars(c))).removeSurrounding("\"") + "'"
        }

        /**
         * Go's message for an invalid escape: [what] holds the bytes of the escape, up to the invalid byte. Go writes
         * them in backquotes, but uses `strconv.Quote` if they have a backquote, a space, a byte that is not UTF-8,
         * or a character that Go cannot print.
         */
        private fun invalidEscape(what: ByteArray): JsonError {
            val text = String(what)
            val plain = text.toByteArray().contentEquals(what) &&
                text.codePoints().noneMatch { it == '`'.code || Character.isWhitespace(it) || Character.isSpaceChar(it) || !RegoText.isGoPrintable(it) }
            return JsonError("invalid escape sequence ${if (plain) "`$text`" else quote(what)} in string")
        }

        /** Go's `strconv.Quote` of [bytes]. A byte that does not start a valid UTF-8 sequence becomes `\xNN`. */
        private fun quote(bytes: ByteArray): String = buildString {
            append('"')
            var j = 0
            while (j < bytes.size) {
                val n = (1..minOf(4, bytes.size - j)).firstOrNull { n ->
                    String(bytes, j, n).let { it.codePointCount(0, it.length) == 1 && it.toByteArray().contentEquals(bytes.copyOfRange(j, j + n)) }
                }
                if (n == null) append("\\x%02x".format(bytes[j].toInt() and 0xFF)) else append(RegoText.quote(String(bytes, j, n)).removeSurrounding("\""))
                j += n ?: 1
            }
            append('"')
        }

        /**
         * Reads the 4 hex digits of a `\u` escape at [i] and adds the result to [sb].
         * If a low surrogate escape follows and makes a pair, the function reads that escape too.
         * A lone surrogate becomes U+FFFD, as in Go. Returns the index after the escape or escapes.
         */
        fun readUnicodeEscape(s: String, i: Int, sb: StringBuilder): Int {
            fun hex(at: Int) = if (at + 4 <= s.length && (at until at + 4).all { isHexDigit(s[it]) }) s.substring(at, at + 4).toInt(16) else null
            val c = hex(i) ?: throw JsonError("invalid unicode escape")
            val next = i + 4
            if (c in 0xD800..0xDBFF) {
                if (next + 6 <= s.length && s[next] == '\\' && s[next + 1] == 'u') {
                    val lo = hex(next + 2)
                    if (lo != null && lo in 0xDC00..0xDFFF) {
                        sb.append(c.toChar()).append(lo.toChar())
                        return next + 6
                    }
                }
                sb.append('\uFFFD')
            } else if (c in 0xDC00..0xDFFF) sb.append('\uFFFD')
            else sb.append(c.toChar())
            return next
        }

        /** Replaces unpaired UTF-16 surrogates with U+FFFD. Go strings cannot hold unpaired surrogates. */
        @JvmStatic
        fun sanitize(s: String): String {
            var bad = false
            for (i in s.indices) {
                val c = s[i]
                if (c.isHighSurrogate() && (i + 1 >= s.length || !s[i + 1].isLowSurrogate())) bad = true
                if (c.isLowSurrogate() && (i == 0 || !s[i - 1].isHighSurrogate())) bad = true
            }
            if (!bad) return s
            val sb = StringBuilder()
            var i = 0
            while (i < s.length) {
                val c = s[i]
                if (c.isHighSurrogate() && i + 1 < s.length && s[i + 1].isLowSurrogate()) { sb.append(c).append(s[i + 1]); i += 2; continue }
                sb.append(if (c.isSurrogate()) '\uFFFD' else c)
                i++
            }
            return sb.toString()
        }
    }
}
