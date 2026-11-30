package rego4k.stdlib

import rego4k.builtins.*
import rego4k.encodings.*
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.Key
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import java.security.spec.EdECPoint
import java.security.spec.EdECPrivateKeySpec
import java.security.spec.EdECPublicKeySpec
import java.security.spec.MGF1ParameterSpec
import java.security.spec.NamedParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.PSSParameterSpec
import java.security.spec.RSAPrivateCrtKeySpec
import java.security.spec.RSAPublicKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import rego4k.values.*

/** PEM, JWK and signature helpers that the JWT and X.509 builtins share. */
internal object Keys {
    class KeyError(msg: String) : Exception(msg)

    /** A key to sign or verify with. It is an asymmetric [Key] or HMAC secret bytes. */
    class JKey(val key: Key?, val secret: ByteArray?, val alg: String?, val kid: String?)

    data class PemBlock(val type: String, val bytes: ByteArray, val rest: String)

    /** Like Go's `pem.Decode`. Returns the first block, or null. */
    fun pemDecode(s: String): PemBlock? {
        val begin = Regex("-----BEGIN ([^-\\r\\n]*)-----").find(s) ?: return null
        val type = begin.groupValues[1]
        val endMarker = "-----END $type-----"
        val endIdx = s.indexOf(endMarker, begin.range.last + 1)
        if (endIdx < 0) return null
        val body = s.substring(begin.range.last + 1, endIdx)
        val lines = body.lines().map { it.trim() }.filter { it.isNotEmpty() && !it.contains(':') }
        val bytes = try { Base64.getMimeDecoder().decode(lines.joinToString("")) } catch (e: IllegalArgumentException) { return null }
        var restStart = endIdx + endMarker.length
        val nl = s.indexOf('\n', restStart)
        restStart = if (nl < 0) s.length else nl + 1
        return PemBlock(type, bytes, s.substring(restStart))
    }

    fun pemBlocks(s: String): List<PemBlock> {
        val out = ArrayList<PemBlock>()
        var rest = s
        while (true) {
            val b = pemDecode(rest) ?: break
            out += b
            rest = b.rest
        }
        return out
    }

    fun parsePublicKeyDer(der: ByteArray): PublicKey {
        for (alg in listOf("RSA", "EC", "Ed25519", "EdDSA")) {
            try { return KeyFactory.getInstance(alg).generatePublic(X509EncodedKeySpec(der)) } catch (e: Exception) { }
        }
        throw KeyError("failed to parse public key")
    }

    fun parsePrivateKeyPkcs8(der: ByteArray): PrivateKey {
        for (alg in listOf("RSA", "EC", "Ed25519", "EdDSA")) {
            try { return KeyFactory.getInstance(alg).generatePrivate(PKCS8EncodedKeySpec(der)) } catch (e: Exception) { }
        }
        throw KeyError("failed to parse private key")
    }

    /** PKCS#1 RSAPrivateKey DER -> key. */
    fun parsePkcs1(der: ByteArray): PrivateKey {
        val seq = Der.parse(der).children
        val ints = seq.map { BigInteger(it.content) }
        // version, n, e, d, p, q, dp, dq, qi
        return KeyFactory.getInstance("RSA").generatePrivate(RSAPrivateCrtKeySpec(ints[1], ints[2], ints[3], ints[4], ints[5], ints[6], ints[7], ints[8]))
    }

    fun parseCertificate(der: ByteArray): java.security.cert.X509Certificate =
        CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()) as java.security.cert.X509Certificate

    /** The same as `getKeysFromCertOrJWK` in OPA. */
    fun keysFromCertOrJwk(s: String): List<JKey> {
        val block = pemDecode(s)
        if (block != null) {
            if (block.rest.isNotBlank()) throw KeyError("extra data after a PEM certificate block")
            return when (block.type) {
                "CERTIFICATE" -> {
                    val cert = try { parseCertificate(block.bytes) } catch (e: Exception) { throw KeyError("failed to parse a PEM certificate: ${e.message}") }
                    listOf(JKey(cert.publicKey, null, null, null))
                }
                "PUBLIC KEY" -> listOf(JKey(try { parsePublicKeyDer(block.bytes) } catch (e: KeyError) { throw KeyError("failed to parse a PEM public key: ${e.message}") }, null, null, null))
                else -> throw KeyError("failed to extract a Key from the PEM certificate")
            }
        }
        return try { parseJwkSet(s) } catch (e: Exception) { throw KeyError("failed to parse a JWK key (set): ${e.message}") }
    }

    private fun b64u(s: String): ByteArray = Base64.getUrlDecoder().decode(s.trimEnd('='))
    private fun bigU(s: String) = BigInteger(1, b64u(s))

    fun parseJwkSet(s: String): List<JKey> {
        val v = JsonReader.parse(s) as? Obj ?: throw KeyError("not a JSON object")
        val keys = v["keys"]
        return if (keys is Arr) keys.items.map { parseJwk(it as Obj) } else listOf(parseJwk(v))
    }

    private fun curveParams(crv: String): ECParameterSpec {
        val name = when (crv) { "P-256" -> "secp256r1"; "P-384" -> "secp384r1"; "P-521" -> "secp521r1"; else -> throw KeyError("unsupported curve $crv") }
        val p = AlgorithmParameters.getInstance("EC")
        p.init(ECGenParameterSpec(name))
        return p.getParameterSpec(ECParameterSpec::class.java)
    }

    fun parseJwk(o: Obj): JKey {
        fun f(name: String): String? = (o[name] as? Str)?.value
        val alg = f("alg")
        val kid = f("kid")
        return when (f("kty")) {
            "RSA" -> {
                val n = bigU(f("n") ?: throw KeyError("missing n")); val e = bigU(f("e") ?: throw KeyError("missing e"))
                val d = f("d")
                val key: Key = if (d != null) {
                    KeyFactory.getInstance("RSA").generatePrivate(RSAPrivateCrtKeySpec(n, e, bigU(d), bigU(f("p")!!), bigU(f("q")!!), bigU(f("dp")!!), bigU(f("dq")!!), bigU(f("qi")!!)))
                } else KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(n, e))
                JKey(key, null, alg, kid)
            }
            "EC" -> {
                val params = curveParams(f("crv") ?: throw KeyError("missing crv"))
                val d = f("d")
                val key: Key = if (d != null) KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(bigU(d), params))
                else KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(bigU(f("x")!!), bigU(f("y")!!)), params))
                JKey(key, null, alg, kid)
            }
            "OKP" -> {
                if (f("crv") != "Ed25519") throw KeyError("unsupported curve ${f("crv")}")
                val d = f("d")
                val key: Key = if (d != null) KeyFactory.getInstance("Ed25519").generatePrivate(EdECPrivateKeySpec(NamedParameterSpec.ED25519, b64u(d)))
                else {
                    val xb = b64u(f("x")!!)
                    val odd = (xb.last().toInt() and 0x80) != 0
                    xb[xb.size - 1] = (xb.last().toInt() and 0x7f).toByte()
                    val y = BigInteger(1, xb.reversedArray())
                    KeyFactory.getInstance("Ed25519").generatePublic(EdECPublicKeySpec(NamedParameterSpec.ED25519, EdECPoint(odd, y)))
                }
                JKey(key, null, alg, kid)
            }
            "oct" -> JKey(null, b64u(f("k") ?: throw KeyError("missing k")), alg, kid)
            else -> throw KeyError("unsupported kty ${f("kty")}")
        }
    }

    // ------------------------------------------------------------------ algorithms

    fun knownAlg(alg: String) = alg in setOf("HS256", "HS384", "HS512", "RS256", "RS384", "RS512", "PS256", "PS384", "PS512", "ES256", "ES384", "ES512", "EdDSA")

    private fun hashName(alg: String) = "SHA-" + alg.substring(2)

    private fun signatureFor(alg: String): Signature = when {
        alg.startsWith("RS") -> Signature.getInstance("SHA${alg.substring(2)}withRSA")
        alg.startsWith("PS") -> Signature.getInstance("RSASSA-PSS").apply {
            val h = hashName(alg)
            setParameter(PSSParameterSpec(h, "MGF1", MGF1ParameterSpec(h), alg.substring(2).toInt() / 8, 1))
        }
        alg.startsWith("ES") -> Signature.getInstance("SHA${alg.substring(2)}withECDSAinP1363Format")
        alg == "EdDSA" -> Signature.getInstance("Ed25519")
        else -> throw KeyError("unknown JWS algorithm: $alg")
    }

    fun hmac(alg: String, key: ByteArray, data: ByteArray): ByteArray {
        val name = "HmacSHA" + alg.substring(2)
        val mac = Mac.getInstance(name)
        mac.init(if (key.isEmpty()) object : javax.crypto.SecretKey {
            override fun getAlgorithm() = name
            override fun getFormat() = "RAW"
            override fun getEncoded() = ByteArray(0)
        } else SecretKeySpec(key, name))
        return mac.doFinal(data)
    }

    fun verify(alg: String, key: JKey, data: ByteArray, sig: ByteArray): Boolean = try {
        if (alg.startsWith("HS")) {
            val secret = key.secret ?: return false
            MessageDigest.isEqual(hmac(alg, secret, data), sig)
        } else {
            val pub = when (val k = key.key) {
                is PublicKey -> k
                else -> return false
            }
            val s = signatureFor(alg)
            s.initVerify(pub)
            s.update(data)
            s.verify(sig)
        }
    } catch (e: Exception) { false }

    fun sign(alg: String, key: JKey, data: ByteArray): ByteArray {
        if (alg.startsWith("HS")) return hmac(alg, key.secret ?: throw KeyError("invalid key for $alg"), data)
        val priv = key.key as? PrivateKey ?: throw KeyError("invalid key for $alg: a private key is required")
        val s = signatureFor(alg)
        s.initSign(priv)
        s.update(data)
        return s.sign()
    }
}

/** A minimal DER reader. */
internal object Der {
    class Node(val tag: Int, val content: ByteArray, val children: List<Node>, val raw: ByteArray)

    fun parse(b: ByteArray): Node = read(b, 0).first

    private fun read(b: ByteArray, start: Int): Pair<Node, Int> {
        var i = start
        val tag = b[i++].toInt() and 0xff
        var len = b[i++].toInt() and 0xff
        if (len and 0x80 != 0) {
            val n = len and 0x7f
            len = 0
            repeat(n) { len = (len shl 8) or (b[i++].toInt() and 0xff) }
        }
        val content = b.copyOfRange(i, i + len)
        val constructed = tag and 0x20 != 0
        val children = ArrayList<Node>()
        if (constructed) {
            var j = 0
            while (j < content.size) { val (c, next) = read(content, j); children += c; j = next }
        }
        return Node(tag, content, children, b.copyOfRange(start, i + len)) to i + len
    }
}

internal object Jwt {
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

    private fun extractJsonObject(s: String): Obj {
        val v = try { JsonReader.parse(s) } catch (e: JsonReader.JsonError) { throw BuiltinException("invalid JSON: ${e.message}") }
        return v as? Obj ?: throw BuiltinException("decoded JSON type was not an Object")
    }

    fun decodeHeader(t: Token) {
        val h = try { String(b64urlDecode(t.header), Charsets.UTF_8) } catch (e: BuiltinException) { throw BuiltinException("JWT header had invalid encoding: ${e.message}") }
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
        val p = try { String(b64urlDecode(t.payload), Charsets.UTF_8) } catch (e: BuiltinException) { throw BuiltinException("JWT payload had invalid encoding: ${e.message}") }
        val cty = (t.decodedHeader["cty"] as? Str)?.value
        if (cty == "JWT") return decode(p.trim('"', '\''))
        val payload = extractJsonObject(p)
        val sig = decodeSignature(t)
        return Arr(listOf(t.decodedHeader, payload, Str(sig.joinToString("") { "%02x".format(it) })))
    }

    fun verifyWithKeys(jwt: String, keySrc: String, alg: String): Boolean {
        val t = decodeJwt(jwt)
        val keys = try { Keys.keysFromCertOrJwk(keySrc) } catch (e: Keys.KeyError) { throw BuiltinException(e.message ?: "invalid key") }
        val sig = decodeSignature(t)
        decodeHeader(t)
        val header = parseHeader(t.decodedHeader)
        val data = (t.header + "." + t.payload).toByteArray()
        if (header.kid.isNotEmpty()) keys.firstOrNull { it.kid == header.kid }?.let { return Keys.verify(alg, it, data, sig) }
        for (k in keys) {
            if (k.alg != null && k.alg != header.alg) continue
            if (Keys.verify(alg, k, data, sig)) return true
        }
        return false
    }

    fun verifyHmac(jwt: String, secret: String, alg: String): Boolean {
        val t = decodeJwt(jwt)
        val sig = decodeSignature(t)
        return MessageDigest.isEqual(Keys.hmac(alg, secret.toByteArray(), (t.header + "." + t.payload).toByteArray()), sig)
    }

    fun decodeVerify(jwt0: String, c: Obj, nowNanos: Long): Value {
        var keys: List<Keys.JKey>? = null
        var secret = ""
        var cAlg = ""; var cIss = ""; var cAud = ""
        var time: Double? = null
        for ((k, v) in c.entries) {
            val name = (k as? Str)?.value ?: continue
            val s = (v as? Str)?.value
            when (name) {
                "cert" -> keys = try { Keys.keysFromCertOrJwk(s ?: throw BuiltinException("cert constraint: must be a string")) } catch (e: Keys.KeyError) { throw BuiltinException(e.message ?: "invalid key") }
                "secret" -> secret = s ?: throw BuiltinException("secret constraint: must be a string")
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
        val now = time ?: nowNanos.toDouble()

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
            val ok = if (keys != null) {
                val byKid = if (h.kid.isNotEmpty()) keys.firstOrNull { it.kid == h.kid } else null
                if (byKid != null) Keys.verify(h.alg, byKid, data, sig)
                else keys.any { Keys.verify(h.alg, it, data, sig) }
            } else Keys.verify(h.alg, Keys.JKey(null, secret.toByteArray(), null, null), data, sig)
            if (!ok) return unverified
            val p = try { String(b64urlDecode(t.payload), Charsets.UTF_8) } catch (e: BuiltinException) { throw BuiltinException("JWT payload had invalid encoding: ${e.message}") }
            if (h.cty.uppercase() == "JWT") { jwt = p; continue }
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

    /** Returns the `alg` of a raw JSON header. The errors have the jwx style that OPA reports. */
    private fun headerAlg(h: String): String {
        val trimmed = h.trim()
        if (trimmed.isEmpty()) throw BuiltinException("missing or invalid 'alg' header: cannot parse JSON: cannot parse empty string")
        if (!trimmed.startsWith("{")) throw BuiltinException("missing or invalid 'alg' header: jwsbb: header \"alg\" not found")
        val obj = try { JsonReader.parse(trimmed) as? Obj } catch (e: JsonReader.JsonError) { throw BuiltinException("missing or invalid 'alg' header: cannot parse JSON") }
        return (obj?.get("alg") as? Str)?.value ?: throw BuiltinException("missing or invalid 'alg' header: jwsbb: header \"alg\" not found")
    }

    fun encodeSign(headers: String, payload: String, jwk: String): String {
        val keys = try { Keys.parseJwkSet(jwk) } catch (e: Exception) { throw BuiltinException("failed to parse a JWK key (set): ${e.message}") }
        val key = keys.firstOrNull() ?: throw BuiltinException("no keys found")
        val alg = headerAlg(headers)
        if (!Keys.knownAlg(alg)) throw BuiltinException("unknown JWS algorithm: $alg")
        val hdr = JsonReader.parse(headers.trim()) as Obj
        val typ = (hdr["typ"] as? Str)?.value ?: ""
        if ((typ == "" || typ == "JWT") && !(try { JsonReader.parse(payload); true } catch (e: Exception) { false }))
            throw BuiltinException("type is JWT but payload is not JSON")
        val enc = Base64.getUrlEncoder().withoutPadding()
        val signingInput = enc.encodeToString(headers.toByteArray()) + "." + enc.encodeToString(payload.toByteArray())
        val sig = try { Keys.sign(alg, key, signingInput.toByteArray()) } catch (e: Keys.KeyError) { throw BuiltinException(e.message ?: "signing failed") }
        return signingInput + "." + enc.encodeToString(sig)
    }

    private fun verifyBuiltin(name: String, alg: String) = Builtin(name, 2) { args -> Bool(verifyWithKeys(args.str(0), args.str(1), alg)) }

    val all: List<Builtin> = listOf(
        Builtin("io.jwt.decode", 1) { args -> decode(args.str(0)) },
        Builtin("io.jwt.decode_verify", 2) { args -> decodeVerify(args.str(0), args.obj(1), nowNanos) },
        Builtin("io.jwt.verify_hs256", 2) { args -> Bool(verifyHmac(args.str(0), args.str(1), "HS256")) },
        Builtin("io.jwt.verify_hs384", 2) { args -> Bool(verifyHmac(args.str(0), args.str(1), "HS384")) },
        Builtin("io.jwt.verify_hs512", 2) { args -> Bool(verifyHmac(args.str(0), args.str(1), "HS512")) },
        Builtin("io.jwt.encode_sign_raw", 3) { args -> Str(encodeSign(args.str(0), args.str(1), args.str(2))) },
        Builtin("io.jwt.encode_sign", 3) { args ->
            Str(encodeSign(JsonWriter.write(args.obj(0)).toString(), JsonWriter.write(args.obj(1)).toString(), JsonWriter.write(args.obj(2)).toString()))
        },
    ) + listOf("RS256", "RS384", "RS512", "PS256", "PS384", "PS512", "ES256", "ES384", "ES512").map { verifyBuiltin("io.jwt.verify_${it.lowercase()}", it) } +
        verifyBuiltin("io.jwt.verify_eddsa", "EdDSA")
}
