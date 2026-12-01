package rego4k.stdlib.go.fastjson

import rego4k.stdlib.go.GoStrconv

/**
 * A port of the parser of `github.com/valyala/fastjson` v1.6.10. The JWT library of OPA (jwx) reads a JWS header and
 * looks for the `keys` of a JWK set with it. This parser is not strict: it does not examine numbers or escapes.
 * It gives the error messages of fastjson, because OPA shows them. It reads the UTF-8 bytes of the text, as Go does.
 */
internal object FastJson {
    /** A value of fastjson, with its [json] text. A string and an object key keep their raw text, with the escapes. */
    sealed class Value(val typeName: String, val json: String)
    class Obj(val members: List<Pair<String, Value>>, json: String) : Value("object", json)
    class Arr(val items: List<Value>, json: String) : Value("array", json)
    class Str(val raw: String) : Value("string", "\"$raw\"")
    class Num(val raw: String) : Value("number", raw)
    object True : Value("true", "true")
    object False : Value("false", "false")
    object Null : Value("null", "null")

    class ParseError(message: String) : Exception(message)

    /** The maximum depth of nested values (`MaxDepth`). */
    private const val MAX_DEPTH = 300

    /** Go's `fastjson.Parser.Parse`. */
    fun parse(text: String): Value {
        val s = text.toByteArray()
        val start = skipWs(s, 0)
        val (v, end) = try { value(s, start, 0) } catch (e: Failure) {
            throw ParseError("cannot parse JSON: ${e.message}; unparsed tail: ${quotedEnds(s, e.tail)}")
        }
        val tail = skipWs(s, end)
        if (tail < s.size) throw ParseError("unexpected tail: ${quotedEnds(s, tail)}")
        return v
    }

    /**
     * The first value of [text]. The text after it has no effect. fastjson has no such function: jwx reads a key with
     * Go's `json.Decoder`, and the caller uses this function only for a text that the decoder accepts.
     */
    fun parsePrefix(text: String): Value {
        val s = text.toByteArray()
        return try { value(s, skipWs(s, 0), 0).first } catch (e: Failure) { throw ParseError(e.message ?: "cannot parse JSON") }
    }

    /** fastjson's `Value.Get` of one key: the member of an object, or null. A string key without escapes is found first. */
    fun Value.get(key: String): Value? {
        if (this !is Obj) return null
        return members.firstOrNull { it.first == key }?.second ?: members.firstOrNull { unescape(it.first) == key }?.second
    }

    /** fastjson's `Value.StringBytes`: the text of a string, with its escapes replaced. */
    fun Value.string(): String {
        if (this !is Str) throw ParseError("value doesn't contain string; it contains $typeName")
        return unescape(raw)
    }

    /** An error of the parser, with the position of the text that it could not parse. */
    private class Failure(message: String, val tail: Int) : Exception(message)

    private fun isWs(b: Byte) = b == ' '.code.toByte() || b == '\n'.code.toByte() || b == '\t'.code.toByte() || b == '\r'.code.toByte()

    private fun skipWs(s: ByteArray, i: Int): Int {
        var j = i
        while (j < s.size && isWs(s[j])) j++
        return j
    }

    /** Go's `startEndString` and `%q`: a long tail shows only its first and its last 40 bytes. */
    private fun quotedEnds(s: ByteArray, from: Int): String {
        val tail = s.copyOfRange(from, s.size)
        val shown = if (tail.size <= 80) tail else tail.copyOfRange(0, 40) + "...".toByteArray() + tail.copyOfRange(tail.size - 40, tail.size)
        return GoStrconv.quote(shown)
    }

    private fun text(s: ByteArray, from: Int, to: Int) = String(s, from, to - from, Charsets.UTF_8)

    private fun startsWith(s: ByteArray, i: Int, word: String) = i + word.length <= s.size && text(s, i, i + word.length) == word

    /** Go's `cache.parseValue`. Returns the value and the position after it. */
    private fun value(s: ByteArray, i: Int, parentDepth: Int): Pair<Value, Int> {
        if (i >= s.size) throw Failure("cannot parse empty string", i)
        val depth = parentDepth + 1
        if (depth > MAX_DEPTH) throw Failure("too big depth for the nested JSON; it exceeds $MAX_DEPTH", i)
        return when (s[i].toInt().toChar()) {
            '{' -> wrap("cannot parse object") { obj(s, i, depth) }
            '[' -> wrap("cannot parse array") { arr(s, i, depth) }
            '"' -> wrap("cannot parse string") { rawString(s, i + 1).let { (raw, end) -> Str(raw) to end } }
            't' -> literal(s, i, "true", True)
            'f' -> literal(s, i, "false", False)
            'n' -> if (!startsWith(s, i, "null") && i + 3 <= s.size && text(s, i, i + 3).equals("nan", ignoreCase = true)) {
                Num(text(s, i, i + 3)) to i + 3
            } else literal(s, i, "null", Null)
            else -> wrap("cannot parse number") { number(s, i) }
        }
    }

    private fun wrap(context: String, parse: () -> Pair<Value, Int>): Pair<Value, Int> =
        try { parse() } catch (e: Failure) { throw Failure("$context: ${e.message}", e.tail) }

    private fun literal(s: ByteArray, i: Int, word: String, v: Value): Pair<Value, Int> {
        if (!startsWith(s, i, word)) throw Failure("unexpected value found: ${GoStrconv.quote(s.copyOfRange(i, s.size))}", i)
        return v to i + word.length
    }

    /** Go's `cache.parseArray`, for the array that starts at [start]. */
    private fun arr(s: ByteArray, start: Int, depth: Int): Pair<Value, Int> {
        var i = skipWs(s, start + 1)
        if (i >= s.size) throw Failure("missing ']'", i)
        if (s[i] == ']'.code.toByte()) return Arr(emptyList(), text(s, start, i + 1)) to i + 1
        val items = ArrayList<Value>()
        while (true) {
            i = skipWs(s, i)
            val (v, end) = try { value(s, i, depth) } catch (e: Failure) { throw Failure("cannot parse array value: ${e.message}", e.tail) }
            items += v
            i = skipWs(s, end)
            if (i >= s.size) throw Failure("unexpected end of array", i)
            when (s[i]) {
                ','.code.toByte() -> i++
                ']'.code.toByte() -> return Arr(items, text(s, start, i + 1)) to i + 1
                else -> throw Failure("missing ',' after array value", i)
            }
        }
    }

    /** Go's `cache.parseObject`, for the object that starts at [start]. */
    private fun obj(s: ByteArray, start: Int, depth: Int): Pair<Value, Int> {
        var i = skipWs(s, start + 1)
        if (i >= s.size) throw Failure("missing '}'", i)
        if (s[i] == '}'.code.toByte()) return Obj(emptyList(), text(s, start, i + 1)) to i + 1
        val members = ArrayList<Pair<String, Value>>()
        while (true) {
            i = skipWs(s, i)
            if (i >= s.size || s[i] != '"'.code.toByte()) throw Failure("cannot find opening '\"\" for object key", i)
            val (key, keyEnd) = try { rawKey(s, i + 1) } catch (e: Failure) { throw Failure("cannot parse object key: ${e.message}", e.tail) }
            i = skipWs(s, keyEnd)
            if (i >= s.size || s[i] != ':'.code.toByte()) throw Failure("missing ':' after object key", i)
            i = skipWs(s, i + 1)
            val (v, end) = try { value(s, i, depth) } catch (e: Failure) { throw Failure("cannot parse object value: ${e.message}", e.tail) }
            members += key to v
            i = skipWs(s, end)
            if (i >= s.size) throw Failure("unexpected end of object", i)
            when (s[i]) {
                ','.code.toByte() -> i++
                '}'.code.toByte() -> return Obj(members, text(s, start, i + 1)) to i + 1
                else -> throw Failure("missing ',' after object value", i)
            }
        }
    }

    /** Go's `parseRawKey`: a key without a backslash ends at the first `"`. */
    private fun rawKey(s: ByteArray, start: Int): Pair<String, Int> {
        for (i in start until s.size) {
            if (s[i] == '"'.code.toByte()) return text(s, start, i) to i + 1
            if (s[i] == '\\'.code.toByte()) return rawString(s, start)
        }
        throw Failure("missing closing '\"'", s.size)
    }

    /** Go's `parseRawString`: the string ends at the first `"` after an even number of backslashes. */
    private fun rawString(s: ByteArray, start: Int): Pair<String, Int> {
        var i = start
        while (i < s.size) {
            if (s[i] == '"'.code.toByte()) {
                var backslashes = 0
                while (i - backslashes - 1 >= start && s[i - backslashes - 1] == '\\'.code.toByte()) backslashes++
                if (backslashes % 2 == 0) return text(s, start, i) to i + 1
            }
            i++
        }
        throw Failure("missing closing '\"'", s.size)
    }

    /** Go's `parseRawNumber`: the longest run of the characters of a number, or `inf` and `nan` after a sign. */
    private fun number(s: ByteArray, start: Int): Pair<Value, Int> {
        for (i in start until s.size) {
            val c = s[i].toInt().toChar()
            if (c in '0'..'9' || c in ".-eE+") continue
            val n = i - start
            if (n == 0 || (n == 1 && s[start].toInt().toChar() in "-+")) {
                if (i + 3 <= s.size && text(s, i, i + 3).lowercase().let { it == "inf" || it == "nan" }) return Num(text(s, start, i + 3)) to i + 3
                throw Failure("unexpected char: ${GoStrconv.quote(s.copyOfRange(start, start + 1))}", start)
            }
            return Num(text(s, start, i)) to i
        }
        return Num(text(s, start, s.size)) to s.size
    }

    /** Go's `unescapeStringBestEffort`: an escape that is not valid stays as it is. */
    private fun unescape(raw: String): String {
        if ('\\' !in raw) return raw
        val sb = StringBuilder()
        var i = 0
        while (i < raw.length) {
            val c = raw[i++]
            if (c != '\\') {
                sb.append(c)
                continue
            }
            if (i >= raw.length) break // Go drops a backslash at the end.
            when (val e = raw[i++]) {
                '"', '\\', '/' -> sb.append(e)
                'b' -> sb.append('\b')
                'f' -> sb.append('\u000c')
                'n' -> sb.append('\n')
                'r' -> sb.append('\r')
                't' -> sb.append('\t')
                'u' -> {
                    val x = hex4(raw, i)
                    if (x == null) { sb.append("\\u"); continue }
                    i += 4
                    if (!Character.isSurrogate(x.toChar())) { sb.append(x.toChar()); continue }
                    val low = if (raw.startsWith("\\u", i)) hex4(raw, i + 2) else null
                    if (low == null) { sb.append("\\u").append(raw, i - 4, i); continue }
                    val pair = Character.isHighSurrogate(x.toChar()) && Character.isLowSurrogate(low.toChar())
                    if (pair) sb.append(x.toChar()).append(low.toChar()) else sb.append('�')
                    i += 6
                }
                else -> sb.append('\\').append(e)
            }
        }
        return sb.toString()
    }

    private fun hex4(s: String, i: Int): Int? =
        if (i + 4 <= s.length && s.substring(i, i + 4).all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) s.substring(i, i + 4).toInt(16) else null
}
