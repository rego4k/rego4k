package rego4k.signing.keys

import rego4k.signing.errors.SigningException
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.EdECPrivateKey
import java.security.spec.NamedParameterSpec
import java.security.PrivateKey
import java.security.PublicKey
import java.security.cert.CertificateFactory
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import rego4k.optins.Rego4kVolatile

/**
 * Reads the PEM keys that OPA reads for bundle signatures. Decision signing reads the same keys. A PEM block has a type, for example:
 * ```
 * -----BEGIN PUBLIC KEY-----
 * MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEA...
 * -----END PUBLIC KEY-----
 * ```
 * - Public keys: `PUBLIC KEY` (X.509), `RSA PUBLIC KEY` (PKCS#1) and `CERTIFICATE`.
 *   OPA also verifies with a private key, so [publicKey] reads private keys too.
 * - Private keys: `PRIVATE KEY` (PKCS#8), `RSA PRIVATE KEY` (PKCS#1) and `EC PRIVATE KEY` (SEC1).
 * - The key types are RSA, EC and Ed25519.
 *
 * As Go's `pem.Decode` does, the reader ignores the text before a block and the headers (`Comment: text`) of a block.
 * If the base64 of a block is not valid, the reader tries the next block.
 */
object Pem {
    private val RSA_ENCRYPTION = oid("2a864886f70d010101") // 1.2.840.113549.1.1.1
    private val EC_PUBLIC_KEY = oid("2a8648ce3d0201") // 1.2.840.10045.2.1

    /** The public key in [pem], for signature verification. */
    fun publicKey(pem: String): PublicKey {
        val (type, der) = block(pem)
        return when (type) {
            "PUBLIC KEY" -> x509PublicKey(der)
            "RSA PUBLIC KEY" -> x509PublicKey(Der.sequence(Der.sequence(RSA_ENCRYPTION, Der.encode(Der.NULL, ByteArray(0))), Der.encode(Der.BIT_STRING, byteArrayOf(0) + der)))
            "CERTIFICATE" -> CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()).publicKey
            "RSA PRIVATE KEY", "PRIVATE KEY", "EC PRIVATE KEY" -> publicKeyOf(privateKey(pem), der, type)
            else -> throw SigningException("failed to parse PEM block containing the key")
        }
    }

    /** The private key in [pem], for signing. */
    fun privateKey(pem: String): PrivateKey {
        val (type, der) = block(pem)
        return when (type) {
            "PRIVATE KEY" -> pkcs8PrivateKey(der)
            "RSA PRIVATE KEY" -> pkcs8PrivateKey(pkcs8Of(Der.sequence(RSA_ENCRYPTION, Der.encode(Der.NULL, ByteArray(0))), der))
            "EC PRIVATE KEY" -> {
                val curve = Der.read(der).children().first { it.tag == 0xa0 }.children().single()
                pkcs8PrivateKey(pkcs8Of(Der.sequence(EC_PUBLIC_KEY, Der.encode(curve.tag, curve.content)), der))
            }
            else -> throw SigningException("unsupported key type: $type")
        }
    }

    private val BLOCK = Regex("(?:^|\n)-----BEGIN ([^\n]*)-----[ \t\r]*\n(.*?)-----END \\1-----", RegexOption.DOT_MATCHES_ALL)

    /**
     * The type and the DER bytes of the first valid PEM block in [pem], for example `PUBLIC KEY` and its bytes. Throws a
     * [SigningException] if [pem] has no valid block.
     */
    @Rego4kVolatile fun block(pem: String): Pair<String, ByteArray> {
        for (match in BLOCK.findAll(pem)) {
            val base64 = match.groupValues[2].lines().dropWhile { ':' in it }.joinToString("").filterNot { it in " \t\r" }
            val der = try {
                Base64.getDecoder().decode(base64)
            } catch (e: IllegalArgumentException) {
                continue
            }
            return match.groupValues[1] to der
        }
        throw SigningException("failed to parse PEM block containing the key")
    }

    /** The RSA, EC or Ed25519 public key in the X.509 `SubjectPublicKeyInfo` [der] bytes. */
    @Rego4kVolatile fun x509PublicKey(der: ByteArray): PublicKey = keyFactories().firstNotNullOfOrNull { f ->
        runCatching { f.generatePublic(X509EncodedKeySpec(der)) }.getOrNull()
    } ?: throw SigningException("failed to parse the public key")

    /** The RSA, EC or Ed25519 private key in the PKCS#8 [der] bytes. */
    @Rego4kVolatile fun pkcs8PrivateKey(der: ByteArray): PrivateKey = keyFactories().firstNotNullOfOrNull { f ->
        runCatching { f.generatePrivate(PKCS8EncodedKeySpec(der)) }.getOrNull()
    } ?: throw SigningException("failed to parse the private key")

    private fun keyFactories() = listOf(KeyFactory.getInstance("RSA"), KeyFactory.getInstance("EC"), KeyFactory.getInstance("Ed25519"))

    /** A PKCS#8 structure with version 0, the [algorithm] identifier and the [key] in an OCTET STRING. */
    private fun pkcs8Of(algorithm: ByteArray, key: ByteArray) =
        Der.sequence(Der.encode(Der.INTEGER, byteArrayOf(0)), algorithm, Der.encode(Der.OCTET_STRING, key))

    /**
     * The public key of a private key, from the [der] bytes of the PEM block of [type]:
     * - An RSA private key holds the modulus and the public exponent.
     * - An EC private key in SEC1 form can hold its public key in the field `[1]`. PKCS#8 holds the SEC1 form.
     * - An Ed25519 private key is the seed of its key pair.
     */
    private fun publicKeyOf(key: PrivateKey, der: ByteArray, type: String): PublicKey = when (key) {
        is RSAPrivateCrtKey -> KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(key.modulus, key.publicExponent))
        is ECPrivateKey -> {
            val fields = Der.read(der).children()
            if (type == "EC PRIVATE KEY") ecPublicKey(der, fields.first { it.tag == 0xa0 }.children().single())
            else ecPublicKey(fields[2].content, fields[1].children()[1])
        }
        is EdECPrivateKey -> KeyPairGenerator.getInstance("Ed25519").run {
            initialize(NamedParameterSpec.ED25519, Seed(key.bytes.get()))
            generateKeyPair().public
        }
        else -> throw SigningException("unsupported private key type: ${key.algorithm}")
    }

    /** The public key in the field `[1]` of the SEC1 private key [sec1], on the named [curve]. */
    private fun ecPublicKey(sec1: ByteArray, curve: Der.Element): PublicKey {
        val point = Der.read(sec1).children().firstOrNull { it.tag == 0xa1 }?.children()?.single()?.content
            ?: throw SigningException("the EC private key does not hold its public key")
        return x509PublicKey(Der.sequence(Der.sequence(EC_PUBLIC_KEY, Der.encode(curve.tag, curve.content)), Der.encode(Der.BIT_STRING, point)))
    }

    /** A source of random bytes that gives the [seed]. The key pair generator of Ed25519 makes the key pair of this seed. */
    private class Seed(private val seed: ByteArray) : SecureRandom() {
        override fun nextBytes(bytes: ByteArray) {
            seed.copyInto(bytes)
        }
    }

    private fun oid(hex: String) = Der.encode(Der.OBJECT_ID, java.util.HexFormat.of().parseHex(hex))
}
