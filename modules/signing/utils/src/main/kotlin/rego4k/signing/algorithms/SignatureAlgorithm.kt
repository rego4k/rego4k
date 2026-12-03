package rego4k.signing.algorithms

import rego4k.signing.errors.SigningException
import rego4k.signing.keys.Der
import rego4k.signing.keys.Pem
import java.math.BigInteger
import java.security.Key
import java.security.MessageDigest
import java.security.Signature
import java.security.SignatureException
import java.security.interfaces.RSAKey
import java.security.spec.MGF1ParameterSpec
import java.security.spec.PSSParameterSpec
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import rego4k.optins.Rego4kVolatile

/**
 * The JWS algorithms that OPA supports for bundle signatures. Decision signing uses them too. Each one uses the JDK:
 * - `RS*`: RSA with PKCS#1 v1.5 padding.
 * - `PS*`: RSA with PSS padding. The salt has the length of the hash.
 * - `ES*`: ECDSA. A JWS holds `r` and `s` as two numbers of fixed length ([ecSize] bytes each), not as DER. See [SignatureEncoding].
 * - `HS*`: HMAC with a secret. The key text is the secret.
 * - `EdDSA`: Ed25519. The signature has 64 bytes.
 *
 * As Go does, an RSA key with less than 1024 bits causes a [SigningException].
 */
enum class SignatureAlgorithm(private val bits: Int, private val family: Char, private val ecSize: Int = 0) {
    RS256(256, 'R'), RS384(384, 'R'), RS512(512, 'R'),
    PS256(256, 'P'), PS384(384, 'P'), PS512(512, 'P'),
    ES256(256, 'E', 32), ES384(384, 'E', 48), ES512(512, 'E', 66),
    HS256(256, 'H'), HS384(384, 'H'), HS512(512, 'H'),
    EdDSA(0, 'D');

    /** The signature of [data] with the private key or the secret [key]. An ECDSA signature has the [encoding]. */
    fun sign(key: String, data: ByteArray, encoding: SignatureEncoding): ByteArray = when (family) {
        'H' -> hmac(key, data)
        else -> signature().run {
            initSign(checkSize(Pem.privateKey(key), "failed to sign payload with $name"))
            update(data)
            val bytes = sign()
            if (family == 'E' && encoding == SignatureEncoding.JWS) jwsSignature(bytes) else bytes
        }
    }

    /**
     * True if [signature] is the signature of [data] for the public key, private key or secret [key]. An ECDSA signature
     * has the [encoding]. A signature that is not valid for the algorithm, for example an ECDSA signature with the wrong
     * length, gives false.
     */
    fun verify(key: String, data: ByteArray, signature: ByteArray, encoding: SignatureEncoding): Boolean = when (family) {
        'H' -> MessageDigest.isEqual(hmac(key, data), signature)
        'E' -> when (encoding) {
            SignatureEncoding.JWS -> signature.size == 2 * ecSize && jdkVerify(key, data, derSignature(signature))
            SignatureEncoding.DER -> jdkVerify(key, data, signature)
        }
        else -> jdkVerify(key, data, signature)
    }

    private fun jdkVerify(key: String, data: ByteArray, signature: ByteArray): Boolean = try {
        signature().run {
            initVerify(checkSize(Pem.publicKey(key), "failed to verify JWT signature"))
            update(data)
            verify(signature)
        }
    } catch (e: SignatureException) {
        false
    }

    private fun hmac(key: String, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA$bits").run { init(SecretKeySpec(key.toByteArray(), "HmacSHA$bits")); doFinal(data) }

    private fun signature(): Signature = when (family) {
        'R' -> Signature.getInstance("SHA${bits}withRSA")
        'E' -> Signature.getInstance("SHA${bits}withECDSA")
        'D' -> Signature.getInstance("Ed25519")
        else -> Signature.getInstance("RSASSA-PSS").apply {
            setParameter(PSSParameterSpec("SHA-$bits", "MGF1", MGF1ParameterSpec("SHA-$bits"), bits / 8, 1))
        }
    }

    /** Throws a [SigningException] that starts with [message] if [key] is an RSA key with less than 1024 bits, as Go does. */
    private fun <K : Key> checkSize(key: K, message: String): K {
        val bits = (key as? RSAKey)?.modulus?.bitLength() ?: return key
        if (bits < 1024) throw SigningException("$message: crypto/rsa: $bits-bit keys are insecure (see https://go.dev/pkg/crypto/rsa#hdr-Minimum_key_size)")
        return key
    }

    /** The JWS form of the DER ECDSA signature [der] of this algorithm: `r` and `s`, each with [ecSize] bytes. */
    @Rego4kVolatile fun jwsSignature(der: ByteArray): ByteArray =
        Der.read(der).children().map { fixed(BigInteger(1, it.content).toByteArray()) }.reduce { r, s -> r + s }

    /** The DER form of the JWS ECDSA signature [jws] of this algorithm: a SEQUENCE of the INTEGERs `r` and `s`. */
    @Rego4kVolatile fun derSignature(jws: ByteArray): ByteArray {
        val (r, s) = listOf(jws.copyOfRange(0, ecSize), jws.copyOfRange(ecSize, jws.size)).map { BigInteger(1, it).toByteArray() }
        return Der.sequence(Der.encode(Der.INTEGER, r), Der.encode(Der.INTEGER, s))
    }

    private fun fixed(n: ByteArray): ByteArray {
        val digits = n.dropWhile { it == 0.toByte() }.toByteArray()
        return ByteArray(ecSize - digits.size) + digits
    }

    companion object {
        fun of(name: String): SignatureAlgorithm = entries.firstOrNull { it.name == name } ?: throw SigningException("unknown signature algorithm: $name")
    }
}
