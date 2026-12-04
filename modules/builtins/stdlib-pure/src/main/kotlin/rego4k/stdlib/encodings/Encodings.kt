package rego4k.stdlib.encodings

import rego4k.budgets.Budget
import rego4k.budgets.BudgetMeter
import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.types.ObjectType
import rego4k.builtins.*
import rego4k.encodings.*
import rego4k.values.*
import rego4k.stdlib.go.GoFmt
import rego4k.stdlib.go.GoUrl
import rego4k.optins.Rego4kVolatile

/** The encoding builtins: base64, hex, URL query and JSON. The `rego4k-builtins-yaml` module has the YAML builtins. */
object Encodings {
    private val base64Encoder = java.util.Base64.getEncoder()
    private val base64UrlEncoder = java.util.Base64.getUrlEncoder()

    /** OPA's message for a value of `urlquery.encode_object` that is not a string, or an array or a set of strings. */
    private const val ENCODE_OBJECT_VALUES = "operand 1 values must be string, array[string], or set[string]"

    /** The string of the bytes that [s] encodes. The bytes need not be UTF-8. */
    @Rego4kVolatile fun decodeBase64(base64: Base64, s: ByteArray): Str =
        try { Str(base64.decode(s)) } catch (e: Base64.CorruptInputException) { throw BuiltinException(e.message!!) }

    /** OPA adds the padding that some base64url encoders omit (RFC 7515, Appendix C). */
    private fun padBase64Url(s: ByteArray): ByteArray = if (s.lastOrNull() == '='.code.toByte()) s else when (s.size % 4) {
        2 -> s + "==".toByteArray()
        3 -> s + "=".toByteArray()
        1 -> throw BuiltinException("illegal base64url string: ${Str(s).value}")
        else -> s
    }

    /** Go's `hex.DecodeString`. It reads bytes, so an error shows the first byte of a character that is not ASCII. */
    @Rego4kVolatile fun hexDecode(src: ByteArray): Str {
        fun value(i: Int): Int {
            val b = src[i].toInt() and 0xFF
            val v = if (b < 0x80) Character.digit(b, 16) else -1
            if (v < 0) throw BuiltinException(GoFmt.sprintf(Str("encoding/hex: invalid byte: %#U"), listOf(GoFmt.Int64(b.toLong())), BudgetMeter(Budget.UNLIMITED)).value)
            return v
        }
        val out = ByteArray(src.size / 2) { ((value(2 * it) shl 4) or value(2 * it + 1)).toByte() }
        if (src.size % 2 == 1) {
            value(src.size - 1)
            throw BuiltinException("encoding/hex: odd length hex string")
        }
        return Str(out)
    }

    /** Go's `url.QueryEscape`: each byte that is not a letter, a digit or one of `-_.~` becomes `%XX`, and a space becomes `+`. */
    @Rego4kVolatile fun queryEscape(s: ByteArray): String = buildString {
        for (b in s) {
            val c = (b.toInt() and 0xFF).toChar()
            when (c) {
                in 'a'..'z', in 'A'..'Z', in '0'..'9', '-', '_', '.', '~' -> append(c)
                ' ' -> append('+')
                else -> append("%%%02X".format(c.code))
            }
        }
    }

    private fun queryUnescape(s: Str): Str =
        try { GoUrl.queryUnescape(s) } catch (e: GoUrl.UrlError) { throw BuiltinException(e.message!!) }

    val all = listOf(
        Builtin.Pure("base64.encode", Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Serializes the input string into base64 encoding.") { args -> Str(base64Encoder.encodeToString(args.bytes(0))) },
        Builtin.Pure("base64.decode", Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Deserializes the base64 encoded input string.") { args -> decodeBase64(Base64.std, args.bytes(0)) },
        Builtin.Pure("base64.is_valid", Type.function("x" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Verifies the input string is base64 encoded.") { args ->
            val s = (args[0] as? Str)?.bytes() ?: return@Pure Bool.FALSE
            Bool(try { Base64.std.decode(s); true } catch (e: Base64.CorruptInputException) { false })
        },
        Builtin.Pure("base64url.encode", Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Serializes the input string into base64url encoding.") { args -> Str(base64UrlEncoder.encodeToString(args.bytes(0))) },
        Builtin.Pure("base64url.encode_no_pad", Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Serializes the input string into base64url encoding without padding.") { args -> Str(base64UrlEncoder.withoutPadding().encodeToString(args.bytes(0))) },
        Builtin.Pure("base64url.decode", Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Deserializes the base64url encoded input string.") { args -> decodeBase64(Base64.url, padBase64Url(args.bytes(0))) },
        Builtin.Pure("hex.encode", Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Serializes the input string using hex-encoding.") { args -> Str(args.bytes(0).joinToString("") { "%02x".format(it) }) },
        Builtin.Pure("hex.decode", Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Deserializes the hex-encoded input string.") { args -> hexDecode(args.bytes(0)) },
        Builtin.Pure("urlquery.encode", Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Encodes the input string into a URL-encoded string.") { args -> Str(queryEscape(args.bytes(0))) },
        Builtin.Pure("urlquery.decode", Type.function("x" to ScalarType.STRING, result = "y" to ScalarType.STRING), description = "Decodes a URL-encoded input string.") { args -> queryUnescape(args.strValue(0)) },
        Builtin.Pure("urlquery.encode_object", Type.function("object" to Type.objectOf(ScalarType.STRING, Type.anyOf(ScalarType.STRING, Type.arrayOf(ScalarType.STRING), Type.setOf(ScalarType.STRING))), result = "y" to ScalarType.STRING), description = "Encodes the given object into a URL encoded query string.") { args ->
            // As OPA's ast.JSON does, a key that is not a string becomes its JSON text. If two keys get the same text,
            // the last one stays. As Go's url.Values.Encode does, the result has the keys in the order of their bytes.
            val fields = sortedMapOf<Str, Value>()
            for ((k, v) in args.obj(0).entries) fields[k as? Str ?: Str(JsonWriter.write(k).toString())] = v
            val parts = ArrayList<String>()
            for ((k, v) in fields) {
                val items = when (v) {
                    is Str -> listOf(v)
                    is Arr -> v.items
                    is SetV -> v.toList()
                    else -> throw OperandTypeException(ENCODE_OBJECT_VALUES)
                }
                items.forEach { parts += queryEscape(k.bytes()) + "=" + queryEscape((it as? Str)?.bytes() ?: throw OperandTypeException(ENCODE_OBJECT_VALUES)) }
            }
            Str(parts.joinToString("&"))
        },
        Builtin.Pure("urlquery.decode_object", Type.function("x" to ScalarType.STRING, result = "object" to Type.objectOf(ScalarType.STRING, Type.arrayOf(ScalarType.STRING))), description = "Decodes the given URL query string into an object.") { args ->
            val query = try { GoUrl.parseQuery(args.strValue(0)) } catch (e: GoUrl.UrlError) { throw BuiltinException(e.message!!) }
            Obj(query.map { (k, v) -> k to Arr(v) })
        },
        Builtin.Pure("json.marshal", Type.function("x" to Type.ANY, result = "y" to ScalarType.STRING), description = "Serializes the input term to JSON.") { args -> Str(JsonWriter.write(args[0]).toString()) },
        Builtin.Pure("json.marshal_with_options", Type.function("x" to Type.ANY, "opts" to ObjectType(listOf(Str("indent") to ScalarType.STRING, Str("prefix") to ScalarType.STRING, Str("pretty") to ScalarType.BOOLEAN), (ScalarType.STRING to Type.ANY)), result = "y" to ScalarType.STRING), description = "Serializes the input term JSON, with additional formatting options via the `opts` parameter. `opts` accepts keys `pretty` (enable multi-line/formatted JSON), `prefix` (string to prefix lines with, default empty string) and `indent` (string to indent with, default `\\t`).") { args ->
            val opts = args.obj(1)
            var pretty = false
            var prefix = ""
            var indent = "\t"
            // OPA's messages. The index of a key counts the keys before it, and OPA uses it as an operand number.
            for ((index, entry) in opts.entries.withIndex()) {
                val (k, v) = entry
                val key = (k as? Str)?.value ?: throw OperandTypeException(
                    "operand 2 failed to stringify key ${RegoText.format(k)} at index $index: ${typeError(index, k, "string").message}"
                )
                fun string(): String = (v as? Str)?.value ?: throw OperandTypeException(
                    "operand 2 key ${RegoText.format(k)} failed cast to string: ${typeError(index, v, "string").message}"
                )
                when (key) {
                    "pretty" -> pretty = (v as? Bool)?.value ?: throw OperandTypeException("operand 2 key ${RegoText.format(k)} failed cast to bool")
                    "prefix" -> prefix = string()
                    "indent" -> indent = string()
                    else -> throw OperandTypeException("operand 2 object contained unknown key ${RegoText.format(k)}")
                }
            }
            val hasLayout = opts["prefix"] != null || opts["indent"] != null
            if (!pretty && !(opts["pretty"] == null && hasLayout)) Str(JsonWriter.write(args[0]).toString())
            else {
                meter.spend(prettySize(args[0], prefix.length + indent.length))
                Str(JsonWriter.pretty(args[0], prefix, indent))
            }
        },
        Builtin.Pure("json.unmarshal", Type.function("x" to ScalarType.STRING, result = "y" to Type.ANY), description = "Deserializes the input string.") { args ->
            try { JsonReader.unmarshal(args.strValue(0)) } catch (e: JsonReader.JsonError) { throw BuiltinException(e.message ?: "invalid json") }
        },
        Builtin.Pure("json.is_valid", Type.function("x" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Verifies the input string is a valid JSON document.") { args ->
            Bool((args[0] as? Str)?.let { JsonReader.isValid(it.value) } ?: false)
        },
    )
}

/**
 * The most characters of layout that `JsonWriter.pretty` writes for [v], for the budget of the query. Each value and
 * each closing bracket starts a line, and a line has at most the prefix and one indent for each level: [layout] is
 * the length of the prefix and the indent together. A long indent on a deep value thus costs the steps of its size.
 */
private fun prettySize(v: Value, layout: Int): Long {
    var lines = 0L
    var depth = 0
    val pending = ArrayDeque(listOf(v to 1))
    while (pending.isNotEmpty()) {
        val (value, level) = pending.removeLast()
        lines += 2
        depth = maxOf(depth, level)
        when (value) {
            is Arr -> value.items.forEach { pending += it to level + 1 }
            is SetV -> value.forEach { pending += it to level + 1 }
            is Obj -> value.entries.forEach { pending += it.value to level + 1 }
            else -> {}
        }
    }
    return lines * layout * depth
}
