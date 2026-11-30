package rego4k.stdlib.encodings

import rego4k.builtins.*
import rego4k.values.RegoText
import rego4k.encodings.*
import java.math.BigDecimal
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Base64
import rego4k.values.*

/** The encoding builtins: base64, hex, URL query and JSON. The `rego4k-yaml` module has the YAML builtins. */
internal object Encodings {
    private val b64 = Base64.getEncoder()
    private val b64url = Base64.getUrlEncoder()

    private fun decodeB64(s: String, url: Boolean): ByteArray {
        val clean = s
        return try {
            if (url) {
                Base64.getUrlDecoder().decode(if (clean.length % 4 != 0 && !clean.contains('=')) clean else clean)
            } else Base64.getDecoder().decode(clean)
        } catch (e: IllegalArgumentException) {
            throw BuiltinException("illegal base64 data at input byte ${firstBad(clean, url)}")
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
        // Validate the escapes in the same way as Go.
        var i = 0
        while (i < s.length) {
            if (s[i] == '%') {
                val h = s.substring(i + 1, minOf(s.length, i + 3))
                if (h.length < 2 || !h.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) throw BuiltinException("invalid URL escape ${RegoText.quote(s.substring(i, minOf(s.length, i + 3)))}")
                i += 3
            } else i++
        }
        return URLDecoder.decode(s, StandardCharsets.UTF_8)
    }

    val all = listOf(
        Builtin("base64.encode", 1) { args -> Str(b64.encodeToString(args.str(0).toByteArray())) },
        Builtin("base64.decode", 1) { args -> Str(bytesToString(decodeB64(args.str(0), false))) },
        Builtin("base64.is_valid", 1) { args ->
            val s = args.str(0)
            Bool(s.length % 4 == 0 && try { Base64.getDecoder().decode(s); true } catch (e: IllegalArgumentException) { false })
        },
        Builtin("base64url.encode", 1) { args -> Str(b64url.encodeToString(args.str(0).toByteArray())) },
        Builtin("base64url.encode_no_pad", 1) { args -> Str(b64url.withoutPadding().encodeToString(args.str(0).toByteArray())) },
        Builtin("base64url.decode", 1) { args -> Str(bytesToString(decodeB64(args.str(0), true))) },
        Builtin("hex.encode", 1) { args -> Str(args.str(0).toByteArray().joinToString("") { "%02x".format(it) }) },
        Builtin("hex.decode", 1) { args ->
            val s = args.str(0)
            s.forEach { c -> if (!(c.isDigit() || c.lowercaseChar() in 'a'..'f')) throw BuiltinException("encoding/hex: invalid byte: U+%04X %s".format(c.code, "'$c'")) }
            if (s.length % 2 != 0) throw BuiltinException("encoding/hex: odd length hex string")
            Str(bytesToString(ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }))
        },
        Builtin("urlquery.encode", 1) { args -> Str(queryEscape(args.str(0))) },
        Builtin("urlquery.decode", 1) { args -> Str(queryUnescape(args.str(0))) },
        Builtin("urlquery.encode_object", 1) { args ->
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
        Builtin("urlquery.decode_object", 1) { args ->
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
        Builtin("json.marshal", 1) { args -> Str(JsonWriter.write(args[0]).toString()) },
        Builtin("json.marshal_with_options", 2) { args ->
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
        Builtin("json.unmarshal", 1) { args ->
            try { JsonReader.parse(args.str(0)) } catch (e: JsonReader.JsonError) { throw BuiltinException(e.message ?: "invalid json") }
        },
        Builtin("json.is_valid", 1) { args ->
            Bool(try { JsonReader.parse(args.str(0)); true } catch (e: Exception) { false })
        },
    )
}
