package rego4k.builtins

import rego4k.*
import java.math.BigDecimal
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64

/** Minimal JSON reader producing [Value]s (numbers kept exact). */
internal class JsonReader(private val s: String) {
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
        /** Numbers with exponents beyond this are rejected (OPA treats them as undefined). */
        const val MAX_EXPONENT = 32768L

        fun parse(s: String): Value = JsonReader(s).readDocument()

        /**
         * Reads the 4 hex digits of a `\u` escape at [i] (and a following low surrogate escape, if paired),
         * appending to [sb]. Lone surrogates become U+FFFD, as in Go. Returns the index after the escape(s).
         */
        fun readUnicodeEscape(s: String, i: Int, sb: StringBuilder): Int {
            if (i + 4 > s.length) throw JsonError("invalid unicode escape")
            val c = s.substring(i, i + 4).toIntOrNull(16) ?: throw JsonError("invalid unicode escape")
            var next = i + 4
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

        /** Replaces unpaired UTF-16 surrogates with U+FFFD (Go strings cannot hold them). */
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

/** JSON writer matching Go's encoding/json output for OPA values. */
internal object JsonWriter {
    fun write(v: Value, sb: StringBuilder = StringBuilder(), escapeHtml: Boolean = true): StringBuilder {
        when (v) {
            is Null -> sb.append("null")
            is Bool -> sb.append(v.value)
            is Num -> sb.append(Num.format(v.value))
            is Str -> quote(v.value, sb, escapeHtml)
            is Arr -> { sb.append('['); v.items.forEachIndexed { i, x -> if (i > 0) sb.append(','); write(x, sb, escapeHtml) }; sb.append(']') }
            is SetV -> { sb.append('['); v.forEachIndexed { i, x -> if (i > 0) sb.append(','); write(x, sb, escapeHtml) }; sb.append(']') }
            is Obj -> {
                sb.append('{')
                v.entries.map { (k, x) -> keyString(k) to x }.sortedWith { a, b -> Str.compareCodePoints(a.first, b.first) }
                    .forEachIndexed { i, (k, x) -> if (i > 0) sb.append(','); quote(k, sb, escapeHtml); sb.append(':'); write(x, sb, escapeHtml) }
                sb.append('}')
            }
        }
        return sb
    }

    fun keyString(k: Value) = if (k is Str) k.value else Rego.format(k)

    fun quote(s: String, sb: StringBuilder, escapeHtml: Boolean = true) {
        sb.append('"')
        for (c in s) when {
            c == '"' -> sb.append("\\\"")
            c == '\\' -> sb.append("\\\\")
            c == '\n' -> sb.append("\\n")
            c == '\r' -> sb.append("\\r")
            c == '\t' -> sb.append("\\t")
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
                    v.entries.map { (k, x) -> keyString(k) to x }.sortedWith { a, b -> Str.compareCodePoints(a.first, b.first) }
                        .forEachIndexed { i, (k, x) -> if (i > 0) sb.append(','); nl(depth + 1); quote(k, sb); sb.append(": "); go(x, depth + 1) }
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

internal object Encoding {
    private val b64 = Base64.getEncoder()
    private val b64url = Base64.getUrlEncoder()

    private fun decodeB64(s: String, url: Boolean): ByteArray {
        val clean = s
        return try {
            if (url) {
                Base64.getUrlDecoder().decode(if (clean.length % 4 != 0 && !clean.contains('=')) clean else clean)
            } else Base64.getDecoder().decode(clean)
        } catch (e: IllegalArgumentException) {
            throw err("illegal base64 data at input byte ${firstBad(clean, url)}")
        }
    }

    private fun firstBad(s: String, url: Boolean): Int {
        val alphabet = if (url) "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_" else "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        s.forEachIndexed { i, c -> if (c !in alphabet && c != '=') return i }
        return s.length - (s.length % 4).let { if (it == 0) 0 else it }
    }

    private fun bytesToString(b: ByteArray): String = String(b, StandardCharsets.UTF_8)

    private fun queryEscape(s: String): String = URLEncoder.encode(s, StandardCharsets.UTF_8).replace("*", "%2A").replace("%7E", "~")

    private fun queryUnescape(s: String): String {
        // validate escapes like Go
        var i = 0
        while (i < s.length) {
            if (s[i] == '%') {
                if (i + 2 >= s.length + 0 && i + 2 > s.length - 1 + 1) throw err("invalid URL escape ${Rego.quote(s.substring(i))}")
                val h = s.substring(i + 1, minOf(s.length, i + 3))
                if (h.length < 2 || !h.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) throw err("invalid URL escape ${Rego.quote(s.substring(i, minOf(s.length, i + 3)))}")
                i += 3
            } else i++
        }
        return URLDecoder.decode(s, StandardCharsets.UTF_8)
    }

    val all = listOf(
        b("base64.encode", 1) { args -> Str(b64.encodeToString(args.str(0).toByteArray())) },
        b("base64.decode", 1) { args -> Str(bytesToString(decodeB64(args.str(0), false))) },
        b("base64.is_valid", 1) { args ->
            val s = args.str(0)
            Bool(s.length % 4 == 0 && try { Base64.getDecoder().decode(s); true } catch (e: IllegalArgumentException) { false })
        },
        b("base64url.encode", 1) { args -> Str(b64url.encodeToString(args.str(0).toByteArray())) },
        b("base64url.encode_no_pad", 1) { args -> Str(b64url.withoutPadding().encodeToString(args.str(0).toByteArray())) },
        b("base64url.decode", 1) { args -> Str(bytesToString(decodeB64(args.str(0), true))) },
        b("hex.encode", 1) { args -> Str(args.str(0).toByteArray().joinToString("") { "%02x".format(it) }) },
        b("hex.decode", 1) { args ->
            val s = args.str(0)
            s.forEachIndexed { i, c -> if (!(c.isDigit() || c.lowercaseChar() in 'a'..'f')) throw err("encoding/hex: invalid byte: U+%04X %s".format(c.code, "'$c'")) }
            if (s.length % 2 != 0) throw err("encoding/hex: odd length hex string")
            Str(bytesToString(ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }))
        },
        b("urlquery.encode", 1) { args -> Str(queryEscape(args.str(0))) },
        b("urlquery.decode", 1) { args -> Str(queryUnescape(args.str(0))) },
        b("urlquery.encode_object", 1) { args ->
            val o = args.obj(0)
            val parts = ArrayList<String>()
            for ((k, v) in o.entries) {
                val key = (k as? Str)?.value ?: throw typeError(1, k, "string")
                when (v) {
                    is Str -> parts += queryEscape(key) + "=" + queryEscape(v.value)
                    is Arr, is SetV -> (if (v is Arr) v.items else (v as SetV).toList()).forEach {
                        parts += queryEscape(key) + "=" + queryEscape((it as? Str)?.value ?: throw OperandTypeException("operand 1 must be object[string: string|array[string]|set[string]]"))
                    }
                    else -> throw OperandTypeException("operand 1 must be object[string: string|array[string]|set[string]]")
                }
            }
            Str(parts.joinToString("&"))
        },
        b("urlquery.decode_object", 1) { args ->
            val s = args.str(0)
            val out = LinkedHashMap<String, MutableList<Value>>()
            if (s.isNotEmpty()) for (part in s.split('&', ';')) {
                if (part.isEmpty()) continue
                val eq = part.indexOf('=')
                val k = queryUnescape(if (eq >= 0) part.substring(0, eq) else part)
                val v = if (eq >= 0) queryUnescape(part.substring(eq + 1)) else ""
                out.getOrPut(k) { ArrayList() } += Str(v)
            }
            Obj(out.map { (k, v) -> Str(k) to Arr(v) })
        },
        b("json.marshal", 1) { args -> Str(JsonWriter.write(args[0]).toString()) },
        b("json.marshal_with_options", 2) { args ->
            val opts = args.obj(1)
            var pretty = false
            var prefix = ""
            var indent = "\t"
            for ((k, v) in opts.entries) {
                when ((k as? Str)?.value) {
                    "pretty" -> pretty = (v as? Bool)?.value ?: throw OperandTypeException("operand 2 \"pretty\" must be a boolean")
                    "prefix" -> { prefix = (v as? Str)?.value ?: throw OperandTypeException("operand 2 \"prefix\" must be a string"); }
                    "indent" -> { indent = (v as? Str)?.value ?: throw OperandTypeException("operand 2 \"indent\" must be a string"); }
                    else -> throw OperandTypeException("object contained unknown key $k")
                }
            }
            val hasLayout = opts["prefix"] != null || opts["indent"] != null
            if (!pretty && !(opts["pretty"] == null && hasLayout)) Str(JsonWriter.write(args[0]).toString())
            else Str(JsonWriter.pretty(args[0], prefix, indent))
        },
        b("json.unmarshal", 1) { args ->
            try { JsonReader.parse(args.str(0)) } catch (e: JsonReader.JsonError) { throw err(e.message ?: "invalid json") }
        },
        b("json.is_valid", 1) { args ->
            Bool(try { JsonReader.parse(args.str(0)); true } catch (e: Exception) { false })
        },
    )
}
