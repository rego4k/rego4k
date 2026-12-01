package rego4k.stdlib.keys

import rego4k.encodings.JsonReader
import rego4k.stdlib.go.fastjson.FastJson
import rego4k.stdlib.go.fastjson.FastJson.get
import rego4k.stdlib.keys.Keys.JKey
import rego4k.stdlib.keys.Keys.KeyError
import rego4k.values.*
import java.math.BigDecimal
import java.util.Base64

/**
 * The checks of `jwk.Parse` in jwx v3.4.0, the JWT library of OPA, with its error messages. OPA shows these messages.
 * jwx reads a JWK set or a single JWK in these steps:
 * 1. If fastjson finds the member `keys` in the text, the text is a set. Else it is a single key.
 * 2. For each key, jwx reads `kty` and finds if the member `d` exists (the probe). These select the Go type of the key.
 * 3. The Go type reads the members of the key, each with its type. Then it checks that the required members exist.
 *
 * After these checks, [Keys.parseJwk] makes the key. jwx does more checks of the values (for example of `alg`, `crv`
 * and the length of `x`), with other messages.
 */
internal object Jwk {
    /** jwx's `jwk.Parse`: the keys of a JWK set or of a single JWK. */
    fun parse(text: String): List<JKey> {
        val header = try { FastJson.parse(text) } catch (e: FastJson.ParseError) { null }
        if (header?.get("keys") != null) {
            return try { parseSet(text) } catch (e: KeyError) { throw KeyError("jwk.Parse: failed to unmarshal JWK set: ${e.message}") }
        }
        return listOf(try { parseKey(decode(text)) } catch (e: KeyError) { throw KeyError("jwk.Parse: failed to parse sole key: ${e.message}") })
    }

    /** jwx's `set.UnmarshalJSON`, after Go's `json.Unmarshal` checked the syntax of the whole text. */
    private fun parseSet(text: String): List<JKey> {
        try { JsonReader.parse(text) } catch (e: JsonReader.JsonError) { throw KeyError(e.message ?: "invalid JSON") }
        val set = FastJson.parsePrefix(text) as FastJson.Obj
        val keys = ArrayList<JKey>()
        for ((name, value) in set.members) {
            if (stringOf(name) != "keys") continue
            if (value !is FastJson.Arr) throw KeyError("failed to decode \"keys\": expected '[' but got ${goToken(value)}")
            value.items.forEachIndexed { i, item ->
                keys += try { parseKey(item) } catch (e: KeyError) { throw KeyError("failed to decode key #$i in \"keys\": ${e.message}") }
            }
        }
        return keys
    }

    /** The first value of [text], as Go's `json.Decoder.Decode` reads it. The text after it has no effect. */
    private fun decode(text: String): FastJson.Value {
        try { JsonReader.parseFirst(text) } catch (e: JsonReader.JsonError) {
            val message = if (e.message == "unexpected end of JSON input") "unexpected EOF" else e.message
            throw KeyError("jwk.ParseKey: jwk.Parse: failed to probe data: probe: failed to unmarshal data: $message")
        }
        return FastJson.parsePrefix(text)
    }

    /** jwx's `jwk.ParseKey`, for a JSON value. */
    private fun parseKey(key: FastJson.Value): JKey {
        val (kty, private) = try { probe(key) } catch (e: KeyError) {
            throw KeyError("jwk.ParseKey: jwk.Parse: failed to probe data: probe: failed to unmarshal data: ${e.message}")
        }
        val type = KeyType.entries.firstOrNull { it.kty == kty && (it.private == private || it == KeyType.OCT) }
            ?: throw KeyError("jwk.ParseKey: invalid key type from JSON ($kty)")
        try { checkMembers(key as FastJson.Obj, type) } catch (e: KeyError) {
            val goType = "(*jwk.${type.goName})"
            throw KeyError("jwk.ParseKey: failed to unmarshal JSON into key $goType: failed to unmarshal JSON into key $goType: ${e.message}")
        }
        return Keys.parseJwk(JsonReader.parse(key.json) as Obj, kty)
    }

    /**
     * jwx's probe: Go's `json.Unmarshal` into `struct { Kty string; D json.RawMessage }`. As in Go, a member name matches
     * a field without regard to case, and the last match wins. Returns the `kty`, and true if the member `d` exists.
     * Go builds the type of the struct from a map, so the order of its fields in a message changes from run to run.
     */
    private fun probe(key: FastJson.Value): Pair<String, Boolean> {
        if (key is FastJson.Null) return "" to false
        if (key !is FastJson.Obj) {
            throw KeyError("json: cannot unmarshal ${goKind(key)} into Go value of type struct { Kty string \"json:\\\"kty\\\"\"; D jsontext.Value \"json:\\\"d,omitempty\\\"\" }")
        }
        var kty = ""
        var private = false
        var typeError: String? = null
        for ((rawName, value) in key.members) {
            val name = stringOf(rawName)
            if (name.equals("d", ignoreCase = true)) private = true
            if (!name.equals("kty", ignoreCase = true)) continue
            when (value) {
                is FastJson.Str -> kty = stringOf(value.raw)
                is FastJson.Null -> {}
                else -> typeError = typeError ?: "json: cannot unmarshal ${goKind(value)} into Go struct field .kty of type string"
            }
        }
        typeError?.let { throw KeyError(it) }
        return kty to private
    }

    /**
     * The Go types of the keys of jwx: the `kty`, if the key is private (it has `d`), the members with base64 bytes,
     * and the required members in the order of their checks. A symmetric key ignores `d`.
     */
    private enum class KeyType(val kty: String, val private: Boolean, val goName: String, val bytes: Set<String>, val required: List<String>) {
        RSA_PUBLIC("RSA", false, "rsaPublicKey", setOf("e", "n"), listOf("e", "n")),
        RSA_PRIVATE("RSA", true, "rsaPrivateKey", setOf("d", "dp", "dq", "e", "n", "p", "qi", "q"), listOf("d", "e", "n")),
        EC_PUBLIC("EC", false, "ecdsaPublicKey", setOf("x", "y"), listOf("crv", "x", "y")),
        EC_PRIVATE("EC", true, "ecdsaPrivateKey", setOf("d", "x", "y"), listOf("crv", "d", "x", "y")),
        OKP_PUBLIC("OKP", false, "okpPublicKey", setOf("x"), listOf("crv", "x")),
        OKP_PRIVATE("OKP", true, "okpPrivateKey", setOf("d", "x"), listOf("crv", "d", "x")),
        OCT("oct", false, "symmetricKey", setOf("k"), listOf("k")),
    }

    /** The members of each key type that hold a string. */
    private val stringMembers = setOf("kid", "use", "x5t", "x5t#S256", "x5u")

    /** jwx's generated `UnmarshalJSON` of a key type: the members in order, then the required members. A name must match exactly. */
    private fun checkMembers(key: FastJson.Obj, type: KeyType) {
        val present = HashSet<String>()
        for ((rawName, value) in key.members) {
            val name = stringOf(rawName)
            fun typeError(): Nothing = throw KeyError("json: cannot unmarshal ${goKind(value)} into Go value of type string")
            fun memberError(e: KeyError): Nothing = throw KeyError("failed to decode value for key $name: ${e.message}")
            fun readString(): String = try { stringOrNull(value) ?: typeError() } catch (e: KeyError) { throw KeyError("error reading next value: ${e.message}") }
            when (name) {
                // The probe accepts only a string or null for `kty`.
                "kty" -> stringOrNull(value).let { if (it != type.kty) throw KeyError("invalid kty value for RSAPublicKey ($it)") }
                "alg" -> try { stringOrNull(value) ?: typeError() } catch (e: KeyError) { memberError(e) }
                in stringMembers -> try { readString() } catch (e: KeyError) { memberError(e) }
                in type.bytes -> try {
                    if (!isBase64(readString())) throw KeyError("expected base64 encoded []byte (string)")
                } catch (e: KeyError) { memberError(e) }
            }
            present += name
        }
        type.required.firstOrNull { it !in present }?.let { throw KeyError("required field $it is missing") }
    }

    /** The text of a JSON string, or "" for `null` (Go leaves a string empty for `null`), or null for another value. */
    private fun stringOrNull(v: FastJson.Value): String? = when (v) {
        is FastJson.Str -> stringOf(v.raw)
        is FastJson.Null -> ""
        else -> null
    }

    /** The text of the raw JSON string [raw] (without its quotes), as Go decodes it. */
    private fun stringOf(raw: String): String = (JsonReader.parse("\"$raw\"") as Str).value

    /** The kind of a JSON value in a message of Go's `json.UnmarshalTypeError`. */
    private fun goKind(v: FastJson.Value): String = when (v) {
        is FastJson.Obj -> "object"
        is FastJson.Arr -> "array"
        is FastJson.Str -> "string"
        is FastJson.Num -> "number"
        else -> "bool"
    }

    /** A token of Go's `json.Decoder.Token`, as `%v` writes it. The decoder reads a number as a float64. */
    private fun goToken(v: FastJson.Value): String = when (v) {
        is FastJson.Obj -> "{"
        is FastJson.Str -> stringOf(v.raw)
        is FastJson.Num -> Num.format(BigDecimal(v.raw.toDouble().toString()))
        is FastJson.Null -> "<nil>"
        else -> v.json
    }

    /**
     * jwx's base64 decoder: a final `=` selects the encoding with padding, and `+` or `/` selects the standard alphabet.
     * As in Go, the decoder skips `\r` and `\n`.
     */
    private fun isBase64(text: String): Boolean {
        val src = text.filter { it != '\r' && it != '\n' }
        val padded = text.endsWith('=')
        if (padded && src.length % 4 != 0 || !padded && '=' in src) return false
        val decoder = if ('+' in text || '/' in text) Base64.getDecoder() else Base64.getUrlDecoder()
        return try { decoder.decode(src); true } catch (e: IllegalArgumentException) { false }
    }
}
