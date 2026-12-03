package rego4k.stdlib.keys

import rego4k.stdlib.go.x509.X509Error
import rego4k.stdlib.go.x509.certificates.parseCertificate
import rego4k.values.Str
import java.math.BigInteger
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.spec.RSAPublicKeySpec
import rego4k.stdlib.go.x509.PublicKey as X509PublicKey
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPrivateKeySpec
import rego4k.stdlib.go.asn1.parseOid
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.GeneralSecurityException
import java.security.spec.EdECPrivateKeySpec
import java.security.spec.MGF1ParameterSpec
import java.security.spec.NamedParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.PSSParameterSpec
import java.security.spec.RSAPrivateCrtKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import rego4k.optins.Rego4kVolatile

/** PEM, JWK and signature helpers that the JWT and X.509 builtins share. */
@Rego4kVolatile object Keys {
    class KeyError(msg: String) : Exception(msg)

    /** OPA's `verificationKey`: a key of a PEM block or a JWK, with the `alg` and the `kid` of the JWK. */
    class VerificationKey(val alg: String?, val kid: String?, val key: GoKey)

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

    /** A SEC1 EC private key: the scalar and the object identifier of the curve. */
    fun parseSec1(der: ByteArray): PrivateKey {
        val seq = Der.parse(der).children
        val d = BigInteger(1, seq[1].content)
        val curveOid = parseOid(seq.first { it.tag == 0xa0 }.children[0].content).joinToString(".")
        val crv = when (curveOid) { "1.2.840.10045.3.1.7" -> "secp256r1"; "1.3.132.0.34" -> "secp384r1"; else -> "secp521r1" }
        val p = AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec(crv)) }
        return KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(d, p.getParameterSpec(ECParameterSpec::class.java)))
    }

    /** PKCS#1 RSAPrivateKey DER -> key. */
    fun parsePkcs1(der: ByteArray): PrivateKey {
        val seq = Der.parse(der).children
        val ints = seq.map { BigInteger(it.content) }
        // version, n, e, d, p, q, dp, dq, qi
        return KeyFactory.getInstance("RSA").generatePrivate(RSAPrivateCrtKeySpec(ints[1], ints[2], ints[3], ints[4], ints[5], ints[6], ints[7], ints[8]))
    }

    /**
     * The Go key of the public key of a certificate. A key that a JWT cannot use keeps the name of its Go type. Go has
     * no key (nil) for an algorithm that it does not know.
     */
    private fun certificateKey(key: X509PublicKey?): GoKey = when (key) {
        is X509PublicKey.Rsa -> GoKey.RsaPublicKey(RSAPublicKeySpec(key.n, BigInteger.valueOf(key.e)))
        is X509PublicKey.Ecdsa -> GoKey.EcdsaPublicKey(ECPublicKeySpec(ECPoint(key.x, key.y), key.curve.parameters))
        is X509PublicKey.Ed25519 -> GoKey.Ed25519PublicKey(key.key)
        is X509PublicKey.Dsa -> GoKey.Unusable("*dsa.PublicKey")
        is X509PublicKey.MlDsa -> GoKey.Unusable("*mldsa.PublicKey")
        null -> GoKey.Unusable("<nil>")
    }

    /**
     * OPA's `parseKeysFromCertOrJWK`. jwx exports each key of a JWK set into a Go key of any type, so a key that Go
     * cannot make is an error. OPA ignores a key with an algorithm that a JWT cannot have.
     */
    fun keysFromCertOrJwk(s: Str): List<VerificationKey> {
        val block = pemDecode(s.value)
        if (block != null) {
            if (block.rest.isNotBlank()) throw KeyError("extra data after a PEM certificate block")
            val key = when (block.type) {
                "CERTIFICATE" -> certificateKey(
                    try { parseCertificate(block.bytes).publicKey } catch (e: X509Error) { throw KeyError("failed to parse a PEM certificate: ${e.message}") },
                )
                "PUBLIC KEY" -> GoKey.of(try { parsePublicKeyDer(block.bytes) } catch (e: KeyError) { throw KeyError("failed to parse a PEM public key: ${e.message}") })
                else -> throw KeyError("failed to extract a Key from the PEM certificate")
            }
            return listOf(VerificationKey(null, null, key))
        }
        val keys = try { Jwk.parse(s) } catch (e: KeyError) { throw KeyError("failed to parse a JWK key (set): jwk.ParseString: failed to parse string: ${e.message}") }
        return keys.mapNotNull { jwk ->
            val key = jwk.export(JwkKey.Destination.ANY)
            if (jwk.alg != null && !knownAlg(jwk.alg)) null else VerificationKey(jwk.alg, jwk.kid, key)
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

    /**
     * OPA's verification of a signature with the [key], as the `io.jwt.verify_*` builtins do it. The key must be the
     * public key of the algorithm, or the secret bytes for HMAC.
     */
    fun verify(alg: String, key: GoKey, data: ByteArray, sig: ByteArray): Boolean = try {
        when {
            alg.startsWith("HS") -> key is GoKey.Bytes && MessageDigest.isEqual(hmac(alg, key.bytes, data), sig)
            else -> {
                val public = when {
                    alg.startsWith("RS") || alg.startsWith("PS") -> (key as? GoKey.RsaPublicKey)?.let { KeyFactory.getInstance("RSA").generatePublic(it.spec) }
                    alg.startsWith("ES") -> (key as? GoKey.EcdsaPublicKey)?.let { KeyFactory.getInstance("EC").generatePublic(it.spec) }
                    else -> (key as? GoKey.Ed25519PublicKey)?.let { ed25519PublicKey(it.x) }
                }
                public != null && signatureFor(alg).run {
                    initVerify(public)
                    update(data)
                    verify(sig)
                }
            }
        }
    } catch (e: GeneralSecurityException) { false }

    /** The prefix of the DER of an Ed25519 `SubjectPublicKeyInfo`, before the 32 bytes of the key. */
    private val ed25519Prefix = byteArrayOf(0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00)

    private fun ed25519PublicKey(x: ByteArray): PublicKey = KeyFactory.getInstance("Ed25519").generatePublic(X509EncodedKeySpec(ed25519Prefix + x))

    /**
     * Signs [data] with [alg] and the [key] that [JwkKey.signingKey] gave. As Go does, it checks an RSA key before it
     * signs ([RsaSigningKeys]).
     */
    fun sign(alg: String, key: GoKey, data: ByteArray): ByteArray = try {
        val private = when (key) {
            is GoKey.Bytes -> return hmac(alg, key.bytes, data)
            is GoKey.RsaPrivateKey -> rsaPrivateKey(alg, key)
            is GoKey.EcdsaPrivateKey -> KeyFactory.getInstance("EC").generatePrivate(key.spec)
            is GoKey.Ed25519PrivateKey -> KeyFactory.getInstance("Ed25519").generatePrivate(EdECPrivateKeySpec(NamedParameterSpec.ED25519, key.seed))
            else -> throw KeyError("${key.goType} cannot sign")
        }
        signatureFor(alg).run {
            initSign(private)
            update(data)
            sign()
        }
    } catch (e: GeneralSecurityException) {
        throw KeyError(e.message ?: "invalid key")
    }

    /**
     * The Java key of an RSA [key]. For `PS*`, Go's `emsaPSSEncode` needs space for the hash, a salt of the size of the
     * hash, and 2 bytes.
     */
    private fun rsaPrivateKey(alg: String, key: GoKey.RsaPrivateKey): PrivateKey {
        val spec = RsaSigningKeys.spec(key)
        val hashSize = alg.substring(2).toInt() / 8
        if (alg.startsWith("PS") && (key.n.bitLength() + 6) / 8 < 2 * hashSize + 2) throw KeyError("crypto/rsa: message too long for RSA key size")
        return KeyFactory.getInstance("RSA").generatePrivate(spec)
    }
}
