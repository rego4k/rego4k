package rego4k.stdlib.keys

import rego4k.encodings.JsonReader
import rego4k.stdlib.go.GoFmt
import rego4k.stdlib.go.fastjson.FastJson
import rego4k.stdlib.go.fastjson.FastJson.get
import rego4k.stdlib.keys.Keys.JKey
import rego4k.stdlib.keys.Keys.KeyError
import rego4k.values.*
import rego4k.stdlib.go.x509.nistPointError
import java.math.BigDecimal
import java.math.BigInteger
import java.util.Base64

/**
 * The checks of `jwk.Parse` in jwx v3.4.0, the JWT library of OPA, with its error messages. OPA shows these messages.
 * jwx reads a JWK set or a single JWK in these steps:
 * 1. If fastjson finds the member `keys` in the text, the text is a set. Else it is a single key.
 * 2. For each key, jwx reads `kty` and finds if the member `d` exists (the probe). These select the Go type of the key.
 * 3. The Go type reads the members of the key, each with its type. An `alg` and a `crv` must be known values.
 *    Then it checks that the required members exist.
 * 4. The `Validate` of the key checks the values, for example the length of `x` and the point of an EC key.
 *
 * After these checks, [Keys.parseJwk] makes the key. jwx makes the key of Go only when it signs or verifies, so the
 * errors of [Keys.parseJwk] are not the errors of jwx.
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
        val members = try { checkMembers(key as FastJson.Obj, type) } catch (e: KeyError) {
            val goType = "(*jwk.${type.goName})"
            throw KeyError("jwk.ParseKey: failed to unmarshal JSON into key $goType: failed to unmarshal JSON into key $goType: ${e.message}")
        }
        validate(type, members)?.let {
            throw KeyError("jwk.ParseKey: jwk.Parse: key validation failed: key validation failed: jwk.${type.validationName}: $it")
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
     * and the required members in the order of their checks. A symmetric key ignores `d`. The [validationName] is in the
     * messages of `Validate`. An EC or OKP key has a `crv`.
     */
    private enum class KeyType(
        val kty: String, val private: Boolean, val goName: String, val validationName: String, val bytes: Set<String>, val required: List<String>,
    ) {
        RSA_PUBLIC("RSA", false, "rsaPublicKey", "RSAPublicKey", setOf("e", "n"), listOf("e", "n")),
        RSA_PRIVATE("RSA", true, "rsaPrivateKey", "RSAPrivateKey", setOf("d", "dp", "dq", "e", "n", "p", "qi", "q"), listOf("d", "e", "n")),
        EC_PUBLIC("EC", false, "ecdsaPublicKey", "ECDSAPublicKey", setOf("x", "y"), listOf("crv", "x", "y")),
        EC_PRIVATE("EC", true, "ecdsaPrivateKey", "ECDSAPrivateKey", setOf("d", "x", "y"), listOf("crv", "d", "x", "y")),
        OKP_PUBLIC("OKP", false, "okpPublicKey", "OKPPublicKey", setOf("x"), listOf("crv", "x")),
        OKP_PRIVATE("OKP", true, "okpPrivateKey", "OKPPrivateKey", setOf("d", "x"), listOf("crv", "d", "x")),
        OCT("oct", false, "symmetricKey", "SymmetricKey", setOf("k"), listOf("k")),
    }

    /** The members of each key type that hold a string. */
    private val stringMembers = setOf("kid", "use", "x5t", "x5t#S256", "x5u")

    /** The names of jwx's registry of algorithms: the signature, key encryption and content encryption algorithms. */
    private val algorithms = setOf(
        "ES256", "ES256K", "ES384", "ES512", "EdDSA", "Ed25519", "HS256", "HS384", "HS512", "none", "PS256", "PS384", "PS512",
        "RS256", "RS384", "RS512",
        "A128GCMKW", "A128KW", "A192GCMKW", "A192KW", "A256GCMKW", "A256KW", "dir", "ECDH-ES", "ECDH-ES+A128KW", "ECDH-ES+A192KW",
        "ECDH-ES+A256KW", "PBES2-HS256+A128KW", "PBES2-HS384+A192KW", "PBES2-HS512+A256KW", "RSA1_5", "RSA-OAEP", "RSA-OAEP-256",
        "RSA-OAEP-384", "RSA-OAEP-512",
        "A128CBC-HS256", "A128GCM", "A192CBC-HS384", "A192GCM", "A256CBC-HS512", "A256GCM",
    )

    /** jwx's elliptic curves. secp256k1 needs a build tag of jwx, which OPA does not set. */
    private val curves = setOf("Ed25519", "Ed448", "P-256", "P-384", "P-521", "X25519", "X448")

    /** The members of a key that the validation of jwx uses: the decoded base64 members (the last of each name), and `crv`. */
    private class Members(val bytes: Map<String, ByteArray>, val crv: String)

    /**
     * jwx's generated `UnmarshalJSON` of a key type: the members in order, then the required members. A name must match exactly.
     * An `alg` must be in the registry of algorithms, and a `crv` of an EC or OKP key must be a known curve.
     */
    private fun checkMembers(key: FastJson.Obj, type: KeyType): Members {
        val present = HashSet<String>()
        val bytes = HashMap<String, ByteArray>()
        var crv = ""
        for ((rawName, value) in key.members) {
            val name = stringOf(rawName)
            fun typeError(): Nothing = throw KeyError("json: cannot unmarshal ${goKind(value)} into Go value of type string")
            fun memberError(e: KeyError): Nothing = throw KeyError("failed to decode value for key $name: ${e.message}")
            fun readString(): String = try { stringOrNull(value) ?: typeError() } catch (e: KeyError) { throw KeyError("error reading next value: ${e.message}") }
            when {
                // The probe accepts only a string or null for `kty`.
                name == "kty" -> stringOrNull(value).let { if (it != type.kty) throw KeyError("invalid kty value for RSAPublicKey ($it)") }
                name == "alg" -> try {
                    val alg = stringOrNull(value) ?: typeError()
                    if (alg !in algorithms) throw KeyError("invalid key value: ${quotedPreview(alg)}: invalid key algorithm")
                } catch (e: KeyError) { memberError(e) }
                name == "crv" && "crv" in type.required -> try {
                    crv = try { stringOrNull(value) ?: typeError() } catch (e: KeyError) { throw KeyError("failed to unmarshal EllipticCurveAlgorithm: ${e.message}") }
                    if (crv !in curves) throw KeyError("unknown EllipticCurveAlgorithm: ${GoFmt.goQuote(crv)}")
                } catch (e: KeyError) { memberError(e) }
                name in stringMembers -> try { readString() } catch (e: KeyError) { memberError(e) }
                name in type.bytes -> try {
                    bytes[name] = decodeBase64(readString()) ?: throw KeyError("expected base64 encoded []byte (string)")
                } catch (e: KeyError) { memberError(e) }
            }
            present += name
        }
        type.required.firstOrNull { it !in present }?.let { throw KeyError("required field $it is missing") }
        return Members(bytes, crv)
    }

    /** Go's `%q` of an algorithm in jwx's error: at most 64 code points, then `...`. */
    private fun quotedPreview(alg: String): String =
        GoFmt.goQuote(if (alg.codePointCount(0, alg.length) <= 64) alg else alg.substring(0, alg.offsetByCodePoints(0, 64)) + "...")

    /** The byte length of a coordinate of each curve of jwx's ECDSA keys, by the name of the curve. */
    private val ecdsaKeySizes = mapOf("P-256" to 32, "P-384" to 48, "P-521" to 66)

    /**
     * jwx's `Validate` of a key of the [type] with the decoded [members]: the message of the first error, or null.
     * The required members exist. OPA does not set a minimum size of an RSA modulus or exponent.
     */
    private fun validate(type: KeyType, members: Members): String? {
        val bytes = members.bytes
        fun empty(name: String) = bytes[name]?.isEmpty() ?: true
        return when (type.kty) {
            "oct" -> if (empty("k")) "missing \"k\" field" else null
            "RSA" -> {
                val e = BigInteger(1, bytes.getValue("e"))
                when {
                    BigInteger(1, bytes.getValue("n")).signum() == 0 -> "missing \"n\" value"
                    e.signum() == 0 -> "missing \"e\" value"
                    !e.testBit(0) -> "invalid rsa public exponent: must be a positive odd integer"
                    e.bitLength() >= 64 -> "rsa public exponent too large for this platform: ${e.bitLength()} bits (max 63)"
                    type.private && empty("d") -> "missing \"d\" value"
                    else -> null
                }
            }
            "EC" -> {
                val crv = members.crv
                val size = ecdsaKeySizes[crv] ?: return "invalid curve algorithm ${GoFmt.goQuote(crv)}: unknown elliptic curve algorithm: ${GoFmt.goQuote(crv)}"
                val x = bytes.getValue("x")
                val y = bytes.getValue("y")
                when {
                    x.size != size -> "invalid \"x\" length (${x.size}) for curve ${GoFmt.goQuote(crv)}"
                    y.size != size -> "invalid \"y\" length (${y.size}) for curve ${GoFmt.goQuote(crv)}"
                    BigInteger(1, x).signum() == 0 && BigInteger(1, y).signum() == 0 -> "invalid ECDSA public key: identity point is not a valid public key"
                    else -> ecdsaPointError(crv, x, y) ?: if (type.private && bytes["d"]?.size != size) {
                        "invalid \"d\" length (${bytes["d"]?.size ?: 0}) for curve ${GoFmt.goQuote(crv)}"
                    } else null
                }
            }
            else -> {
                val x = bytes.getValue("x")
                val d = bytes["d"]
                when {
                    x.isEmpty() -> "missing \"x\" field"
                    members.crv == "Ed25519" && x.size != 32 -> "ed25519: wrong public key size"
                    members.crv == "X25519" && x.size != 32 -> "x25519: wrong public key size"
                    !type.private -> null
                    d == null || d.isEmpty() -> "missing \"d\" field"
                    members.crv == "Ed25519" && d.size != 32 -> "ed25519: wrong private key size"
                    members.crv == "X25519" && d.size != 32 -> "x25519: wrong private key size"
                    else -> null
                }
            }
        }
    }

    /** jwx's `validateECDSAPoint` for a NIST curve: the coordinates fit the field, and crypto/ecdh accepts the point. */
    private fun ecdsaPointError(crv: String, x: ByteArray, y: ByteArray): String? {
        val bits = crv.substring(2).toInt()
        val xBits = BigInteger(1, x).bitLength()
        val yBits = BigInteger(1, y).bitLength()
        if (xBits > bits) return "invalid ECDSA public key: x coordinate is $xBits bits, exceeds curve ${GoFmt.goQuote(crv)} field size of $bits bits"
        if (yBits > bits) return "invalid ECDSA public key: y coordinate is $yBits bits, exceeds curve ${GoFmt.goQuote(crv)} field size of $bits bits"
        return nistPointError(crv.replace("-", ""), byteArrayOf(4) + x + y)?.let { "invalid ECDSA public key: $it" }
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
    private fun decodeBase64(text: String): ByteArray? {
        val src = text.filter { it != '\r' && it != '\n' }
        val padded = text.endsWith('=')
        if (padded && src.length % 4 != 0 || !padded && '=' in src) return null
        val decoder = if ('+' in text || '/' in text) Base64.getDecoder() else Base64.getUrlDecoder()
        return try { decoder.decode(src) } catch (e: IllegalArgumentException) { null }
    }
}
