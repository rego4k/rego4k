package rego4k.stdlib.keys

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
import rego4k.encodings.JsonReader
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
