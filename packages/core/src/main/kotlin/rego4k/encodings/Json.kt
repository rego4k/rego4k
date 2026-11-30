package rego4k.encodings

import java.math.BigDecimal
import rego4k.values.*

/**
 * Reads JSON text into a [Value], with the same results as Go's `encoding/json` gives in OPA.
 *
 * Use this reader for JSON text that a policy reads: `json.unmarshal`, `json.is_valid`, JWT headers and payloads,
 * `http.send` response bodies, and the schemas of `json.match_schema`. The results of these builtins must be the same
 * as in OPA, and they must not change with the JSON library of the application. Thus this reader does not use a JSON
 * library. The application's JSON library has a different job: it reads and writes the documents (input, data,
 * results) at the edge of the application, and the `rego4k-http4k` module converts its nodes to [Value]s and back.
 *
 * The differences from a general JSON library:
 * - **Numbers stay exact.** A number becomes a [Num] with a `BigDecimal`, as OPA keeps the JSON text of a number.
 *   Some libraries change numbers to `Double` (Moshi does this for all numbers). If the exponent of a number is
 *   larger than [MAX_EXPONENT], the reader rejects the number, as OPA does.
 * - **The error messages are Go's.** For example `invalid character 'x' after top-level value` and
 *   `unexpected end of JSON input`. Builtins show these messages in their errors, and the conformance tests examine them.
 * - **Strings are valid Unicode.** An unpaired surrogate (in an escape such as `\ud800`, or in the text) becomes
 *   U+FFFD, because a Go string cannot hold it. [sanitize] does the same for strings that come from other sources.
 */
class JsonReader(private val s: String) {
    private var i = 0

    class JsonError(msg: String) : Exception(msg)

    fun readDocument(): Value {
        ws()
        val v = value()
        ws()
        if (i != s.length) throw JsonError("invalid character '${s[i]}' after top-level value")
        return v
    }

    private fun ws() { while (i < s.length && s[i] in " \t\r\n") i++ }

    private fun value(): Value {
        if (i >= s.length) throw JsonError("unexpected end of JSON input")
        return when (val c = s[i]) {
            '{' -> {
                i++; ws()
                val out = ArrayList<Pair<Value, Value>>()
                if (peek('}')) { i++; return Obj(out) }
                while (true) {
                    ws()
                    if (!peek('"')) throw JsonError("invalid character looking for beginning of object key string")
                    val k = string()
                    ws(); expect(':'); ws()
                    out += Str(k) to value()
                    ws()
                    if (peek(',')) { i++; continue }
                    expect('}'); break
                }
                Obj(out)
            }
            '[' -> {
                i++; ws()
                val out = ArrayList<Value>()
                if (peek(']')) { i++; return Arr(out) }
                while (true) {
                    ws(); out += value(); ws()
                    if (peek(',')) { i++; continue }
                    expect(']'); break
                }
                Arr(out)
            }
            '"' -> Str(string())
            't' -> lit("true", Bool.TRUE)
            'f' -> lit("false", Bool.FALSE)
            'n' -> lit("null", Null)
            else -> if (c == '-' || c.isDigit()) number() else throw JsonError("invalid character '$c' looking for beginning of value")
        }
    }

    private fun peek(c: Char) = i < s.length && s[i] == c
    private fun expect(c: Char) { if (!peek(c)) throw JsonError(if (i >= s.length) "unexpected end of JSON input" else "invalid character '${s[i]}'"); i++ }
    private fun lit(w: String, v: Value): Value {
        if (!s.startsWith(w, i)) throw JsonError("invalid character '${s[i]}' looking for beginning of value")
        i += w.length; return v
    }

    private fun number(): Value {
        val start = i
        if (peek('-')) i++
        if (peek('0')) i++ else { if (i >= s.length || !s[i].isDigit()) throw JsonError("invalid number"); while (i < s.length && s[i].isDigit()) i++ }
        if (peek('.')) { i++; if (i >= s.length || !s[i].isDigit()) throw JsonError("invalid number"); while (i < s.length && s[i].isDigit()) i++ }
        if (peek('e') || peek('E')) { i++; if (peek('+') || peek('-')) i++; if (i >= s.length || !s[i].isDigit()) throw JsonError("invalid number"); while (i < s.length && s[i].isDigit()) i++ }
        val text = s.substring(start, i)
        val d = BigDecimal(text)
        if (Math.abs(d.scale().toLong()) > MAX_EXPONENT) throw JsonError("number exponent out of range")
        return Num(d, text)
    }

    private fun string(): String {
        expect('"')
        val sb = StringBuilder()
        while (true) {
            if (i >= s.length) throw JsonError("unexpected end of JSON input")
            val c = s[i++]
            when {
                c == '"' -> return sb.toString()
                c == '\\' -> {
                    if (i >= s.length) throw JsonError("unexpected end of JSON input")
                    when (val e = s[i++]) {
                        '"' -> sb.append('"'); '\\' -> sb.append('\\'); '/' -> sb.append('/')
                        'b' -> sb.append('\b'); 'f' -> sb.append('\u000c'); 'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t')
                        'u' -> { i = readUnicodeEscape(s, i, sb) }
                        else -> throw JsonError("invalid escape '\\$e'")
                    }
                }
                c < ' ' -> throw JsonError("invalid character in string literal")
                else -> sb.append(c)
            }
        }
    }

    companion object {
        /** The reader rejects a number with an exponent larger than this limit. OPA makes such a number undefined. */
        const val MAX_EXPONENT = 32768L

        fun parse(s: String): Value = JsonReader(s).readDocument()

        /** The first JSON value in [s]. As in Go's `json.Decoder.Decode`, the text after the value has no effect. */
        fun parseFirst(s: String): Value = JsonReader(s).run { ws(); value() }

        /**
         * Reads the 4 hex digits of a `\u` escape at [i] and adds the result to [sb].
         * If a low surrogate escape follows and makes a pair, the function reads that escape too.
         * A lone surrogate becomes U+FFFD, as in Go. Returns the index after the escape or escapes.
         */
        fun readUnicodeEscape(s: String, i: Int, sb: StringBuilder): Int {
            if (i + 4 > s.length) throw JsonError("invalid unicode escape")
            val c = s.substring(i, i + 4).toIntOrNull(16) ?: throw JsonError("invalid unicode escape")
            val next = i + 4
            if (c in 0xD800..0xDBFF) {
                if (next + 6 <= s.length && s[next] == '\\' && s[next + 1] == 'u') {
                    val lo = s.substring(next + 2, next + 6).toIntOrNull(16)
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
 * - Object keys are in order of their code points, as Go sorts map keys. A key that is not a string
 *   becomes its JSON text ([keyString]), for example `{1.0: "a", [1]: "b"}` becomes `{"1.0":"a","[1]":"b"}`.
 * - Sets become arrays, in the order of the set.
 * - `<`, `>` and `&` become `\u003c`, `\u003e` and `\u0026` if `escapeHtml` is true, as in Go's `json.Marshal`.
 *   U+2028 and U+2029 always become escapes. Backspace and form feed become `\b` and `\f`, as in Go 1.22 and later.
 *   Other control characters become `\u00XX`.
 * - Numbers have their [Num.text], for example `1.0` and `1e2` from source, and `100` for a computed number.
 */
object JsonWriter {
    fun write(v: Value, sb: StringBuilder = StringBuilder(), escapeHtml: Boolean = true): StringBuilder {
        when (v) {
            is Null -> sb.append("null")
            is Bool -> sb.append(v.value)
            is Num -> sb.append(v.text)
            is Str -> quote(v.value, sb, escapeHtml)
            is Arr -> { sb.append('['); v.items.forEachIndexed { i, x -> if (i > 0) sb.append(','); write(x, sb, escapeHtml) }; sb.append(']') }
            is SetV -> { sb.append('['); v.forEachIndexed { i, x -> if (i > 0) sb.append(','); write(x, sb, escapeHtml) }; sb.append(']') }
            is Obj -> {
                sb.append('{')
                jsonEntries(v).entries.forEachIndexed { i, (k, x) -> if (i > 0) sb.append(','); quote(k, sb, escapeHtml); sb.append(':'); write(x, sb, escapeHtml) }
                sb.append('}')
            }
        }
        return sb
    }

    /**
     * The JSON key of the object key [k], as OPA makes it: a string stays the same, and another value becomes its
     * compact JSON text, for example `1.0`, `null` or `[1,"a"]`.
     */
    fun keyString(k: Value) = if (k is Str) k.value else write(k).toString()

    /**
     * The entries of [o] with their JSON keys, in the order of the code points of the keys. If two keys have the same
     * JSON key, for example `1` and `"1"`, the key that is later in the order of values wins, as in OPA.
     */
    private fun jsonEntries(o: Obj): Map<String, Value> =
        o.entries.associate { (k, x) -> keyString(k) to x }.toSortedMap(Str::compareCodePoints)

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

    fun pretty(v: Value, prefix: String, indent: String): String {
        val sb = StringBuilder()
        fun go(v: Value, depth: Int) {
            fun nl(d: Int) { sb.append('\n').append(prefix); repeat(d) { sb.append(indent) } }
            when (v) {
                is Arr, is SetV -> {
                    val items = if (v is Arr) v.items else (v as SetV).toList()
                    if (items.isEmpty()) { sb.append("[]"); return }
                    sb.append('[')
                    items.forEachIndexed { i, x -> if (i > 0) sb.append(','); nl(depth + 1); go(x, depth + 1) }
                    nl(depth); sb.append(']')
                }
                is Obj -> {
                    if (v.isEmpty()) { sb.append("{}"); return }
                    sb.append('{')
                    jsonEntries(v).entries.forEachIndexed { i, (k, x) -> if (i > 0) sb.append(','); nl(depth + 1); quote(k, sb); sb.append(": "); go(x, depth + 1) }
                    nl(depth); sb.append('}')
                }
                else -> write(v, sb)
            }
        }
        sb.append(prefix)
        go(v, 0)
        return sb.toString()
    }
}
