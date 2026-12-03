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
        fun parse(s: String): Value = JsonReader(s).parsed()

        /** As [parse] of the text of [s]. A message shows a byte that is not UTF-8 as Go does, for example `'\xff'`. */
        fun parse(s: Str): Value = of(s).parsed()

        /**
         * Reads the text of [text] as OPA's `util.UnmarshalJSON` does, for `json.unmarshal`. A message shows a byte that is
         * not UTF-8 as Go does, for example `'\xff'`. Go's `json.Decoder` reads the first value.
         * Then OPA reads one more token: any token except `null` is an error. Thus `1 null x` gives 1.
         */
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
        fun isValid(s: String): Boolean = try {
            JsonReader(s).run { first(); ws(); i == s.length }
        } catch (e: JsonError) {
            false
        }

        /** The first JSON value in [s]. As in Go's `json.Decoder.Decode`, the text after the value has no effect. */
        fun parseFirst(s: String): Value = JsonReader(s).run { checked(first()) }

        /** As [parseFirst] of the text of [s]. A message shows a byte that is not UTF-8 as Go does, for example `'\xff'`. */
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

/**
 * Writes a [Value] as JSON text. The text is the same as Go's `encoding/json` writes in OPA.
 *
 * Use this writer for JSON text that a policy makes or that a builtin sends: `json.marshal`,
 * `json.marshal_with_options`, `http.send` request bodies, AWS request signatures and JWTs. A signature
 * covers the exact bytes, so the bytes must be the same as in OPA. See [JsonReader] for the reason that this
 * code does not use a JSON library.
 *
 * The output:
 * - It is compact: there are no spaces. [pretty] gives the indented form of `json.MarshalIndent`.
 * - Object keys are in the order of their bytes, as Go sorts map keys. A key that is not a string
 *   becomes its JSON text ([jsonKey]), for example `{1.0: "a", [1]: "b"}` becomes `{"1.0":"a","[1]":"b"}`.
 * - Sets become arrays, in the order of the set.
 * - `<`, `>` and `&` become `\u003c`, `\u003e` and `\u0026` if `escapeHtml` is true, as in Go's `json.Marshal`.
 *   U+2028 and U+2029 always become escapes. Backspace and form feed become `\b` and `\f`, as in Go 1.22 and later.
 *   Other control characters become `\u00XX`.
 * - Numbers have their [Num.text], for example `1.0` and `1e2` from source, and `100` for a computed number.
 */
object JsonWriter {
    fun write(v: Value, sb: StringBuilder = StringBuilder(), escapeHtml: Boolean = true): StringBuilder = write(v, sb, escapeHtml, null)

    /** The indented form of Go's `json.MarshalIndent`: each element on its own line, after the [prefix] and one [indent] for each level. */
    fun pretty(v: Value, prefix: String, indent: String): String = write(v, StringBuilder(prefix), true, Indent(prefix, indent)).toString()

    private class Indent(val prefix: String, val indent: String)

    /** A value to write, and its depth of nesting. */
    private data class Nested(val value: Value, val depth: Int)

    /**
     * Writes [v] to [sb], compact or with an [indent]. The function uses a loop and a stack of the texts and values
     * that it must still write, not recursion. Thus a value can have any depth of nesting.
     */
    private fun write(v: Value, sb: StringBuilder, escapeHtml: Boolean, indent: Indent?): StringBuilder {
        fun newline(depth: Int) = if (indent == null) "" else "\n" + indent.prefix + indent.indent.repeat(depth)
        val todo = ArrayList<Any>() // the texts and the Nested values to write, the next one last
        todo += Nested(v, 0)
        while (todo.isNotEmpty()) {
            val x = todo.removeLast()
            if (x is String) { sb.append(x); continue }
            val (value, depth) = x as Nested
            // The elements of a collection: the key text of a member of an object (or null), and the value.
            val elements: List<Pair<Str?, Value>> = when (value) {
                is Null -> { sb.append("null"); continue }
                is Bool -> { sb.append(value.value); continue }
                is Num -> { sb.append(value.text); continue }
                is Str -> { quote(value.value, sb, escapeHtml); continue }
                is Arr -> value.items.map { null to it }
                is SetV -> value.map { null to it }
                is Obj -> jsonEntries(value).map { (k, x) -> k to x }
            }
            val (start, end) = if (value is Obj) "{" to "}" else "[" to "]"
            sb.append(start)
            if (elements.isEmpty()) { sb.append(end); continue }
            todo += newline(depth) + end
            for (i in elements.indices.reversed()) {
                val (key, element) = elements[i]
                todo += Nested(element, depth + 1)
                val keyText = key?.let { buildString { quote(it.value, this, escapeHtml); append(if (indent == null) ":" else ": ") } } ?: ""
                todo += (if (i > 0) "," else "") + newline(depth + 1) + keyText
            }
        }
        return sb
    }

    /**
     * The JSON key of the object key [k], as OPA makes it: a string stays the same, and another value becomes its
     * compact JSON text, for example `1.0`, `null` or `[1,"a"]`.
     */
    fun jsonKey(k: Value): Str = k as? Str ?: Str(write(k).toString())

    /**
     * The entries of [o] with their JSON keys, in the order of the bytes of the keys, as Go sorts map keys. If two keys
     * have the same JSON key, for example `1` and `"1"`, the key that is later in the order of values wins, as in OPA.
     */
    private fun jsonEntries(o: Obj): Map<Str, Value> =
        o.entries.associate { (k, x) -> jsonKey(k) to x }.toSortedMap(naturalOrder<Value>())

    fun quote(s: String, sb: StringBuilder, escapeHtml: Boolean = true) {
        sb.append('"')
        for (c in s) when {
            c == '"' -> sb.append("\\\"")
            c == '\\' -> sb.append("\\\\")
            c == '\n' -> sb.append("\\n")
            c == '\r' -> sb.append("\\r")
            c == '\t' -> sb.append("\\t")
            c == '\b' -> sb.append("\\b")
            c == '\u000c' -> sb.append("\\f")
            c < ' ' -> sb.append(String.format("\\u%04x", c.code))
            escapeHtml && (c == '<' || c == '>' || c == '&') -> sb.append(String.format("\\u%04x", c.code))
            c == ' ' || c == ' ' -> sb.append(String.format("\\u%04x", c.code))
            else -> sb.append(c)
        }
        sb.append('"')
    }

}
