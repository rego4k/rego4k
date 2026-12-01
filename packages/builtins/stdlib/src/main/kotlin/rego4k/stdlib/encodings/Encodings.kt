package rego4k.stdlib.encodings

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.types.ObjectType
import rego4k.builtins.*
import rego4k.encodings.*
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import rego4k.values.*
import rego4k.stdlib.go.GoFmt
import rego4k.stdlib.go.GoUrl
import rego4k.stdlib.go.goString

/** The encoding builtins: base64, hex, URL query and JSON. The `rego4k-builtins-yaml` module has the YAML builtins. */
internal object Encodings {
    private val base64Encoder = java.util.Base64.getEncoder()
    private val base64UrlEncoder = java.util.Base64.getUrlEncoder()

    private fun decodeBase64(base64: Base64, s: String): String =
        try { goString(base64.decode(s)) } catch (e: Base64.CorruptInputException) { throw BuiltinException(e.message!!) }

    /** OPA adds the padding that some base64url encoders omit (RFC 7515, Appendix C). */
    private fun padBase64Url(s: String): String = if (s.endsWith("=")) s else when (s.toByteArray().size % 4) {
        2 -> "$s=="
        3 -> "$s="
        1 -> throw BuiltinException("illegal base64url string: $s")
        else -> s
    }

    /** Go's `hex.DecodeString`. It reads the UTF-8 bytes, so an error shows the first byte of a character that is not ASCII. */
    private fun hexDecode(s: String): String {
        val src = s.toByteArray()
        fun value(i: Int): Int {
            val b = src[i].toInt() and 0xFF
            val v = if (b < 0x80) Character.digit(b, 16) else -1
            if (v < 0) throw BuiltinException(GoFmt.sprintf("encoding/hex: invalid byte: %#U", listOf(GoFmt.Int64(b.toLong()))))
            return v
        }
        val out = ByteArray(src.size / 2) { ((value(2 * it) shl 4) or value(2 * it + 1)).toByte() }
        if (src.size % 2 == 1) {
            value(src.size - 1)
            throw BuiltinException("encoding/hex: odd length hex string")
        }
        return goString(out)
    }

    private fun queryEscape(s: String): String = URLEncoder.encode(s, StandardCharsets.UTF_8).replace("*", "%2A").replace("%7E", "~")

    private fun queryUnescape(s: String): String =
        try { GoUrl.queryUnescape(s) } catch (e: GoUrl.UrlError) { throw BuiltinException(e.message!!) }

    val all = listOf(
        Builtin("base64.encode", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(base64Encoder.encodeToString(args.str(0).toByteArray())) },
        Builtin("base64.decode", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(decodeBase64(Base64.std, args.str(0))) },
        Builtin("base64.is_valid", Type.function(ScalarType.STRING, result = ScalarType.BOOLEAN)) { args ->
            val s = (args[0] as? Str)?.value ?: return@Builtin Bool.FALSE
            Bool(try { Base64.std.decode(s); true } catch (e: Base64.CorruptInputException) { false })
        },
        Builtin("base64url.encode", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(base64UrlEncoder.encodeToString(args.str(0).toByteArray())) },
        Builtin("base64url.encode_no_pad", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(base64UrlEncoder.withoutPadding().encodeToString(args.str(0).toByteArray())) },
        Builtin("base64url.decode", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(decodeBase64(Base64.url, padBase64Url(args.str(0)))) },
        Builtin("hex.encode", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(args.str(0).toByteArray().joinToString("") { "%02x".format(it) }) },
        Builtin("hex.decode", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(hexDecode(args.str(0))) },
        Builtin("urlquery.encode", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(queryEscape(args.str(0))) },
        Builtin("urlquery.decode", Type.function(ScalarType.STRING, result = ScalarType.STRING)) { args -> Str(queryUnescape(args.str(0))) },
        Builtin("urlquery.encode_object", Type.function(Type.objectOf(ScalarType.STRING, Type.anyOf(ScalarType.STRING, Type.arrayOf(ScalarType.STRING), Type.setOf(ScalarType.STRING))), result = ScalarType.STRING)) { args ->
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
        Builtin("urlquery.decode_object", Type.function(ScalarType.STRING, result = Type.objectOf(ScalarType.STRING, Type.arrayOf(ScalarType.STRING)))) { args ->
            val query = try { GoUrl.parseQuery(args.str(0)) } catch (e: GoUrl.UrlError) { throw BuiltinException(e.message!!) }
            Obj(query.map { (k, v) -> Str(k) to Arr(v.map(::Str)) })
        },
        Builtin("json.marshal", Type.function(Type.ANY, result = ScalarType.STRING)) { args -> Str(JsonWriter.write(args[0]).toString()) },
        Builtin("json.marshal_with_options", Type.function(Type.ANY, ObjectType(listOf(Str("indent") to ScalarType.STRING, Str("prefix") to ScalarType.STRING, Str("pretty") to ScalarType.BOOLEAN), (ScalarType.STRING to Type.ANY)), result = ScalarType.STRING)) { args ->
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
            else Str(JsonWriter.pretty(args[0], prefix, indent))
        },
        Builtin("json.unmarshal", Type.function(ScalarType.STRING, result = Type.ANY)) { args ->
            try { JsonReader.unmarshal(args.str(0)) } catch (e: JsonReader.JsonError) { throw BuiltinException(e.message ?: "invalid json") }
        },
        Builtin("json.is_valid", Type.function(ScalarType.STRING, result = ScalarType.BOOLEAN)) { args ->
            Bool((args[0] as? Str)?.let { JsonReader.isValid(it.value) } ?: false)
        },
    )
}
