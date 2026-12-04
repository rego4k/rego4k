package rego4k.stdlib.tokens

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.types.ArrayType
import java.security.MessageDigest
import java.util.Base64
import rego4k.builtins.*
import rego4k.encodings.*
import rego4k.stdlib.go.time.unixNano
import rego4k.stdlib.time.Clock
import rego4k.stdlib.time.ClockBuiltin
import rego4k.stdlib.keys.GoKey
import rego4k.stdlib.keys.Keys
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/** The `io.jwt.*` builtins: they decode, verify and sign JSON Web Tokens. */
object Tokens {
    private val unverified get() = Arr(listOf(Bool.FALSE, Obj.EMPTY, Obj.EMPTY))

    /** The base64url decode of OPA. Padding is optional. */
    @Rego4kVolatile fun b64urlDecode(s0: String): ByteArray {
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

    @Rego4kVolatile class Token(val header: String, val payload: String, val signature: String) {
        lateinit var decodedHeader: Obj
    }

    @Rego4kVolatile fun decodeJwt(s: String): Token {
        if (!s.contains('.')) throw BuiltinException("encoded JWT had no period separators")
        val parts = s.split('.')
        if (parts.size != 3) throw BuiltinException("encoded JWT must have 3 sections, found ${parts.size}")
        return Token(parts[0], parts[1], parts[2])
    }

    private fun extractJsonObject(s: Str): Obj {
        val v = try { JsonReader.parse(s) } catch (e: JsonReader.JsonError) { throw BuiltinException("invalid JSON: ${e.message}") }
        return v as? Obj ?: throw BuiltinException("decoded JSON type was not an Object")
    }

    @Rego4kVolatile fun decodeHeader(t: Token) {
        val h = try { Str(b64urlDecode(t.header)) } catch (e: BuiltinException) { throw BuiltinException("JWT header had invalid encoding: ${e.message}") }
        val header = try { extractJsonObject(h) } catch (e: BuiltinException) { throw BuiltinException("bad JWT header: ${e.message}") }
        if (header["enc"] != null) throw BuiltinException("JWT is a JWE object, which is not supported")
        t.decodedHeader = header
    }

    /**
     * The bytes of the signature of [t]. As in OPA, the error of the base64 code has no prefix here. Only
     * `io.jwt.decode` adds "JWT signature had invalid encoding" (see [decode]).
     */
    @Rego4kVolatile fun decodeSignature(t: Token): ByteArray = b64urlDecode(t.signature)

    private val knownHeaders = setOf("alg", "kid", "typ", "cty", "crit", "jku", "jwk", "x5u", "x5c", "x5t", "x5t#S256")

    @Rego4kVolatile class Header(val alg: String, val kid: String, val cty: String, val valid: Boolean)

    @Rego4kVolatile fun parseHeader(h: Obj): Header {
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

    @Rego4kVolatile fun decode(jwt: String): Value {
        val t = decodeJwt(jwt)
        decodeHeader(t)
        val p = try { Str(b64urlDecode(t.payload)) } catch (e: BuiltinException) { throw BuiltinException("JWT payload had invalid encoding: ${e.message}") }
        val cty = (t.decodedHeader["cty"] as? Str)?.value
        if (cty == "JWT") return decode(p.value.trim('"', '\''))
        val payload = extractJsonObject(p)
        val sig = try { decodeSignature(t) } catch (e: BuiltinException) { throw BuiltinException("JWT signature had invalid encoding: ${e.message}") }
        return Arr(listOf(t.decodedHeader, payload, Str(sig.joinToString("") { "%02x".format(it) })))
    }

    @Rego4kVolatile fun verifyWithKeys(t: Token, keySrc: Str, alg: String): Boolean {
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

    @Rego4kVolatile fun verifyHmac(jwt: String, secret: ByteArray, alg: String): Boolean {
        val t = decodeJwt(jwt)
        val sig = decodeSignature(t)
        return MessageDigest.isEqual(Keys.hmac(alg, secret, (t.header + "." + t.payload).toByteArray()), sig)
    }

    /**
     * `io.jwt.decode_verify` of the token [token] with the constraints [c]. As in OPA, the function examines the
     * constraints before it examines the type of the token. Thus an error of the constraints comes first.
     */
    @Rego4kVolatile fun decodeVerify(token: Value, c: Obj, clock: Clock): Value {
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
        val now = time ?: unixNano(clock.now()).toDouble()

        var jwt = (token as? Str)?.value ?: throw typeError(1, token, "string")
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

    /** A builtin that verifies a token with a public key. As OPA does, it decodes the token before it reads the key, operand 2. */
    private fun verifyBuiltin(name: String, alg: String, description: String) =
        Builtin.Pure(name, Type.function("jwt" to ScalarType.STRING, "certificate" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = description) { args ->
        val token = decodeJwt(args.str(0))
        Bool(verifyWithKeys(token, args.strValue(1), alg))
    }

    /** The builtins that read the [Clock]: `io.jwt.decode_verify` reads it if the constraints have no `time`. */
    @Rego4kVolatile fun <B : Builtin> clockBuiltins(builtin: ClockBuiltin<B>): List<B> = listOf(
        builtin("io.jwt.decode_verify", Type.function("jwt" to ScalarType.STRING, "constraints" to Type.objectOf(ScalarType.STRING, Type.ANY), result = "output" to ArrayType(listOf(ScalarType.BOOLEAN, Type.objectOf(Type.ANY, Type.ANY), Type.objectOf(Type.ANY, Type.ANY)), null)),
            "Verifies a JWT signature under parameterized constraints and decodes the claims if it is valid.\n" +
                "Supports the following algorithms: HS256, HS384, HS512, RS256, RS384, RS512, ES256, ES384, ES512, PS256, PS384, PS512, and EdDSA.",
        ) { clock, args -> decodeVerify(args[0], args.obj(1), clock) },
    )

    /** The pure builtins, without the builtins that read the clock. They sign with `HS*`, `RS*` and `EdDSA`, and they fail with `ES*` and `PS*`. */
    val all: List<Builtin> = listOf(
        Builtin.Pure("io.jwt.decode", Type.function("jwt" to ScalarType.STRING, result = "output" to ArrayType(listOf(Type.objectOf(Type.ANY, Type.ANY), Type.objectOf(Type.ANY, Type.ANY), ScalarType.STRING), null)), description = "Decodes a JSON Web Token and outputs it as an object.") { args -> decode(args.str(0)) },
        Builtin.Pure("io.jwt.verify_hs256", Type.function("jwt" to ScalarType.STRING, "secret" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Verifies if a HS256 (secret) JWT signature is valid.") { args -> Bool(verifyHmac(args.str(0), args.bytes(1), "HS256")) },
        Builtin.Pure("io.jwt.verify_hs384", Type.function("jwt" to ScalarType.STRING, "secret" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Verifies if a HS384 (secret) JWT signature is valid.") { args -> Bool(verifyHmac(args.str(0), args.bytes(1), "HS384")) },
        Builtin.Pure("io.jwt.verify_hs512", Type.function("jwt" to ScalarType.STRING, "secret" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Verifies if a HS512 (secret) JWT signature is valid.") { args -> Bool(verifyHmac(args.str(0), args.bytes(1), "HS512")) },
        verifyBuiltin("io.jwt.verify_rs256", "RS256", "Verifies if a RS256 JWT signature is valid."),
        verifyBuiltin("io.jwt.verify_rs384", "RS384", "Verifies if a RS384 JWT signature is valid."),
        verifyBuiltin("io.jwt.verify_rs512", "RS512", "Verifies if a RS512 JWT signature is valid."),
        verifyBuiltin("io.jwt.verify_ps256", "PS256", "Verifies if a PS256 JWT signature is valid."),
        verifyBuiltin("io.jwt.verify_ps384", "PS384", "Verifies if a PS384 JWT signature is valid."),
        verifyBuiltin("io.jwt.verify_ps512", "PS512", "Verifies if a PS512 JWT signature is valid."),
        verifyBuiltin("io.jwt.verify_es256", "ES256", "Verifies if a ES256 JWT signature is valid."),
        verifyBuiltin("io.jwt.verify_es384", "ES384", "Verifies if a ES384 JWT signature is valid."),
        verifyBuiltin("io.jwt.verify_es512", "ES512", "Verifies if a ES512 JWT signature is valid."),
        verifyBuiltin("io.jwt.verify_eddsa", "EdDSA", "Verifies if an EdDSA JWT signature is valid."),
    ) + jwtSigningBuiltins(randomSignatures = false) { name, type, description, fn -> Builtin.Pure(name, type, description = description) { args -> fn(args) } }
}
