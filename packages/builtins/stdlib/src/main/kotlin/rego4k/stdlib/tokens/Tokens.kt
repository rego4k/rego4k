package rego4k.stdlib.tokens

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.types.ArrayType
import rego4k.types.FunctionType
import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
import rego4k.builtins.*
import rego4k.encodings.*
import rego4k.stdlib.go.GoTime
import rego4k.stdlib.go.fastjson.FastJson
import rego4k.stdlib.go.fastjson.FastJson.get
import rego4k.stdlib.go.fastjson.FastJson.string
import rego4k.stdlib.keys.GoKey
import rego4k.stdlib.keys.Jwk
import rego4k.stdlib.keys.Keys
import rego4k.values.*

/** The `io.jwt.*` builtins: they decode, verify and sign JSON Web Tokens. */
internal object Tokens {
    private val unverified get() = Arr(listOf(Bool.FALSE, Obj.EMPTY, Obj.EMPTY))

    /** The base64url decode of OPA. Padding is optional. */
    fun b64urlDecode(s0: String): ByteArray {
        var s = s0
        if (!s.endsWith("=")) {
            when (s.length % 4) {
                0 -> {}
                2 -> s += "=="
                3 -> s += "="
                else -> throw BuiltinException("illegal base64url string: $s0")
            }
        }
        try {
            return Base64.getUrlDecoder().decode(s)
        } catch (e: IllegalArgumentException) {
            val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
            val bad = s.indexOfFirst { it !in alphabet && it != '=' }.let { if (it < 0) s.indexOf('=') else it }
            throw BuiltinException("illegal base64 data at input byte $bad")
        }
    }

    class Token(val header: String, val payload: String, val signature: String) {
        lateinit var decodedHeader: Obj
    }

    fun decodeJwt(s: String): Token {
        if (!s.contains('.')) throw BuiltinException("encoded JWT had no period separators")
        val parts = s.split('.')
        if (parts.size != 3) throw BuiltinException("encoded JWT must have 3 sections, found ${parts.size}")
        return Token(parts[0], parts[1], parts[2])
    }

    private fun extractJsonObject(s: Str): Obj {
        val v = try { JsonReader.parse(s) } catch (e: JsonReader.JsonError) { throw BuiltinException("invalid JSON: ${e.message}") }
        return v as? Obj ?: throw BuiltinException("decoded JSON type was not an Object")
    }

    fun decodeHeader(t: Token) {
        val h = try { Str(b64urlDecode(t.header)) } catch (e: BuiltinException) { throw BuiltinException("JWT header had invalid encoding: ${e.message}") }
        val header = try { extractJsonObject(h) } catch (e: BuiltinException) { throw BuiltinException("bad JWT header: ${e.message}") }
        if (header["enc"] != null) throw BuiltinException("JWT is a JWE object, which is not supported")
        t.decodedHeader = header
    }

    fun decodeSignature(t: Token): ByteArray =
        try { b64urlDecode(t.signature) } catch (e: BuiltinException) { throw BuiltinException("JWT signature had invalid encoding: ${e.message}") }

    private val knownHeaders = setOf("alg", "kid", "typ", "cty", "crit", "jku", "jwk", "x5u", "x5c", "x5t", "x5t#S256")

    class Header(val alg: String, val kid: String, val cty: String, val valid: Boolean)

    fun parseHeader(h: Obj): Header {
        fun s(k: String) = (h[k] as? Str)?.value ?: ""
        var valid = s("alg").isNotEmpty()
        val crit = h["crit"]
        if (crit != null) {
            val names = (crit as? Arr)?.items ?: emptyList()
            if (crit !is Arr || names.isEmpty() || names.any { it !is Str || (it.value in knownHeaders) || h[it] == null }) valid = false
            // This code supports no extensions. Thus a critical extension makes the token invalid.
            if (names.isNotEmpty()) valid = false
        }
        return Header(s("alg"), s("kid"), s("cty"), valid)
    }

    fun decode(jwt: String): Value {
        val t = decodeJwt(jwt)
        decodeHeader(t)
        val p = try { Str(b64urlDecode(t.payload)) } catch (e: BuiltinException) { throw BuiltinException("JWT payload had invalid encoding: ${e.message}") }
        val cty = (t.decodedHeader["cty"] as? Str)?.value
        if (cty == "JWT") return decode(p.value.trim('"', '\''))
        val payload = extractJsonObject(p)
        val sig = decodeSignature(t)
        return Arr(listOf(t.decodedHeader, payload, Str(sig.joinToString("") { "%02x".format(it) })))
    }

    fun verifyWithKeys(t: Token, keySrc: Str, alg: String): Boolean {
        val keys = try { Keys.keysFromCertOrJwk(keySrc) } catch (e: Keys.KeyError) { throw BuiltinException(e.message ?: "invalid key") }
        val sig = decodeSignature(t)
        decodeHeader(t)
        val header = parseHeader(t.decodedHeader)
        val data = (t.header + "." + t.payload).toByteArray()
        if (header.kid.isNotEmpty()) keys.firstOrNull { it.kid == header.kid }?.let { return Keys.verify(alg, it.key, data, sig) }
        for (k in keys) {
            if (k.alg != null && k.alg != header.alg) continue
            if (Keys.verify(alg, k.key, data, sig)) return true
        }
        return false
    }

    fun verifyHmac(jwt: String, secret: ByteArray, alg: String): Boolean {
        val t = decodeJwt(jwt)
        val sig = decodeSignature(t)
        return MessageDigest.isEqual(Keys.hmac(alg, secret, (t.header + "." + t.payload).toByteArray()), sig)
    }

    fun decodeVerify(jwt0: String, c: Obj, timestamp: Instant): Value {
        var keys: List<Keys.VerificationKey>? = null
        var secret = ByteArray(0)
        var cAlg = ""; var cIss = ""; var cAud = ""
        var time: Double? = null
        for ((k, v) in c.entries) {
            val name = (k as? Str)?.value ?: continue
            val s = (v as? Str)?.value
            when (name) {
                "cert" -> keys = try { Keys.keysFromCertOrJwk(v as? Str ?: throw BuiltinException("cert constraint: must be a string")) } catch (e: Keys.KeyError) { throw BuiltinException(e.message ?: "invalid key") }
                "secret" -> secret = (v as? Str)?.bytes() ?: throw BuiltinException("secret constraint: must be a string")
                "alg" -> cAlg = s ?: throw BuiltinException("alg constraint: must be a string")
                "iss" -> cIss = s ?: throw BuiltinException("iss constraint: must be a string")
                "aud" -> cAud = s ?: throw BuiltinException("aud constraint: must be a string")
                "time" -> time = (v as? Num)?.value?.toDouble() ?: throw BuiltinException("time constraint: must be a number")
                else -> throw BuiltinException("unknown token validation constraint: $name")
            }
        }
        val nKeys = (if (keys != null) 1 else 0) + (if (secret.isNotEmpty()) 1 else 0)
        if (nKeys > 1) throw BuiltinException("duplicate key constraints")
        if (nKeys < 1) throw BuiltinException("no key constraint")
        val now = time ?: GoTime.unixNano(timestamp).toDouble()

        var jwt = jwt0
        var header: Obj
        val payload: Obj
        while (true) {
            val t = decodeJwt(jwt)
            decodeHeader(t)
            header = t.decodedHeader
            val h = parseHeader(header)
            if (!h.valid) return unverified
            if (cAlg.isNotEmpty() && cAlg != h.alg) return unverified
            val sig = decodeSignature(t)
            if (!Keys.knownAlg(h.alg)) throw BuiltinException("unknown JWS algorithm: ${h.alg}")
            val data = (t.header + "." + t.payload).toByteArray()
            val ok = if (keys != null) verifyWithAny(keys, h, data, sig) else Keys.verify(h.alg, GoKey.Bytes(secret), data, sig)
            if (!ok) return unverified
            val p = try { Str(b64urlDecode(t.payload)) } catch (e: BuiltinException) { throw BuiltinException("JWT payload had invalid encoding: ${e.message}") }
            if (h.cty.uppercase() == "JWT") { jwt = p.value; continue }
            payload = extractJsonObject(p)
            break
        }
        if (cIss.isNotEmpty()) {
            val iss = (payload["iss"] as? Str)?.value ?: return unverified
            if (iss != cIss) return unverified
        }
        val aud = payload["aud"]
        if (aud != null) {
            val ok = cAud.isNotEmpty() && when (aud) {
                is Str -> aud.value == cAud
                is Arr -> aud.items.any { (it as? Str)?.value == cAud }
                else -> false
            }
            if (!ok) return unverified
        } else if (cAud.isNotEmpty()) return unverified
        val compare = java.math.BigDecimal((now / 1_000_000_000.0).toString())
        payload["exp"]?.let { exp ->
            val n = (exp as? Num)?.value ?: throw BuiltinException("exp value must be a number")
            if (compare >= n) return unverified
        }
        payload["nbf"]?.let { nbf ->
            val n = (nbf as? Num)?.value ?: throw BuiltinException("nbf value must be a number")
            if (compare < n) return unverified
        }
        return Arr(listOf(Bool.TRUE, header, payload))
    }

    /**
     * OPA's `tokenConstraints.verify` with the [keys] of the constraint `cert`. It verifies with jwx's `jwsbb.Verify`, which
     * uses the public key of a private key.
     */
    private fun verifyWithAny(keys: List<Keys.VerificationKey>, header: Header, data: ByteArray, sig: ByteArray): Boolean {
        fun verify(key: Keys.VerificationKey) = Keys.verify(header.alg, key.key.public(), data, sig)
        if (header.kid.isNotEmpty()) keys.firstOrNull { it.kid == header.kid }?.let { return verify(it) }
        return keys.any { (it.alg == null || it.alg == header.alg) && verify(it) }
    }

    /** An error of jwx's `jwsbb.HeaderGetString`. */
    private class HeaderError(message: String) : Exception(message)

    /** jwx's `jwsbb.HeaderParse` and `HeaderGetString`: the string member [name] of a JWS header, as fastjson reads it. */
    private fun headerString(headers: Str, name: String): String = try {
        FastJson.parse(headers.bytes()).get(name)?.string() ?: throw HeaderError("jwsbb: header \"$name\" not found")
    } catch (e: FastJson.ParseError) {
        throw HeaderError(e.message ?: "cannot parse JSON")
    }

    /** The JWS algorithms whose signature uses a random value, so that two signatures of the same input differ. */
    private val randomAlgorithms = setOf("PS256", "PS384", "PS512", "ES256", "ES384", "ES512")

    /**
     * OPA's `commonBuiltinJWTEncodeSign`, with the checks in its order. If [randomSignatures] is false, an algorithm of
     * [randomAlgorithms] fails, because its signature is impure.
     */
    private fun encodeSign(headers: Str, payload: Str, jwk: Str, randomSignatures: Boolean): String {
        val keys = try { Jwk.parse(jwk) } catch (e: Keys.KeyError) { throw BuiltinException(e.message!!) }
        val key = keys.firstOrNull() ?: throw BuiltinException("no keys found in JWK set")
        val alg = try { headerString(headers, "alg") } catch (e: HeaderError) { throw BuiltinException("missing or invalid 'alg' header: ${e.message}") }
        if (!Keys.knownAlg(alg)) throw BuiltinException("unknown JWS algorithm: $alg")
        val typ = try { headerString(headers, "typ") } catch (e: HeaderError) { null }
        if ((typ == null || typ == "JWT") && !JsonReader.isValid(payload.value)) throw BuiltinException("type is JWT but payload is not JSON")
        val enc = Base64.getUrlEncoder().withoutPadding()
        val signingInput = enc.encodeToString(headers.bytes()) + "." + enc.encodeToString(payload.bytes())
        val sig = try {
            val signingKey = key.signingKey(alg)
            if (!randomSignatures && alg in randomAlgorithms) throw BuiltinException("JWS algorithm $alg signs with a random value: add Builtins.impure")
            Keys.sign(alg, signingKey, signingInput.toByteArray())
        } catch (e: Keys.KeyError) {
            throw BuiltinException(e.message!!)
        }
        return signingInput + "." + enc.encodeToString(sig)
    }

    /** A builtin that verifies a token with a public key. As OPA does, it decodes the token before it reads the key, operand 2. */
    private fun verifyBuiltin(name: String, alg: String) = Builtin.Pure(name, Type.function("jwt" to ScalarType.STRING, "certificate" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN)) { args ->
        val token = decodeJwt(args.str(0))
        Bool(verifyWithKeys(token, args.strValue(1), alg))
    }

    /**
     * The builtins that sign a token. [randomSignatures] tells if they sign with the algorithms of [randomAlgorithms].
     * [builtin] makes a builtin of the kind that [randomSignatures] gives.
     */
    private fun encoders(randomSignatures: Boolean, builtin: (String, FunctionType, (List<Value>) -> Value) -> Builtin) = listOf(
        builtin("io.jwt.encode_sign_raw", Type.function("headers" to ScalarType.STRING, "payload" to ScalarType.STRING, "key" to ScalarType.STRING, result = "output" to ScalarType.STRING)) { args ->
            Str(encodeSign(args.strValue(0), args.strValue(1), args.strValue(2), randomSignatures))
        },
        // As in OPA, an operand of any type becomes JSON. Only the type checker wants objects.
        builtin("io.jwt.encode_sign", Type.function("headers" to Type.objectOf(ScalarType.STRING, Type.ANY), "payload" to Type.objectOf(ScalarType.STRING, Type.ANY), "key" to Type.objectOf(ScalarType.STRING, Type.ANY), result = "output" to ScalarType.STRING)) { args ->
            Str(encodeSign(Str(JsonWriter.write(args[0]).toString()), Str(JsonWriter.write(args[1]).toString()), Str(JsonWriter.write(args[2]).toString()), randomSignatures))
        },
    )

    /** The pure builtins. They sign with `HS*`, `RS*` and `EdDSA`, and they fail with `ES*` and `PS*`. */
    val all: List<Builtin> = listOf(
        Builtin.Pure("io.jwt.decode", Type.function("jwt" to ScalarType.STRING, result = "output" to ArrayType(listOf(Type.objectOf(Type.ANY, Type.ANY), Type.objectOf(Type.ANY, Type.ANY), ScalarType.STRING), null))) { args -> decode(args.str(0)) },
        Builtin.Pure("io.jwt.decode_verify", Type.function("jwt" to ScalarType.STRING, "constraints" to Type.objectOf(ScalarType.STRING, Type.ANY), result = "output" to ArrayType(listOf(ScalarType.BOOLEAN, Type.objectOf(Type.ANY, Type.ANY), Type.objectOf(Type.ANY, Type.ANY)), null))) { args -> decodeVerify(args.str(0), args.obj(1), timestamp) },
        Builtin.Pure("io.jwt.verify_hs256", Type.function("jwt" to ScalarType.STRING, "secret" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN)) { args -> Bool(verifyHmac(args.str(0), args.bytes(1), "HS256")) },
        Builtin.Pure("io.jwt.verify_hs384", Type.function("jwt" to ScalarType.STRING, "secret" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN)) { args -> Bool(verifyHmac(args.str(0), args.bytes(1), "HS384")) },
        Builtin.Pure("io.jwt.verify_hs512", Type.function("jwt" to ScalarType.STRING, "secret" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN)) { args -> Bool(verifyHmac(args.str(0), args.bytes(1), "HS512")) },
    ) + encoders(randomSignatures = false) { name, type, fn -> Builtin.Pure(name, type) { args -> fn(args) } } + listOf("RS256", "RS384", "RS512", "PS256", "PS384", "PS512", "ES256", "ES384", "ES512").map { verifyBuiltin("io.jwt.verify_${it.lowercase()}", it) } +
        verifyBuiltin("io.jwt.verify_eddsa", "EdDSA")

    /** The impure builtins that sign a token. They replace the pure builtins, and they also sign with `ES*` and `PS*`. */
    val impure = encoders(randomSignatures = true) { name, type, fn -> Builtin.Impure(name, type) { args -> fn(args) } }
}
