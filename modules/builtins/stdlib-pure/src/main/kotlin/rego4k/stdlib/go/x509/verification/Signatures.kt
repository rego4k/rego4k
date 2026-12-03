package rego4k.stdlib.go.x509.verification

import rego4k.stdlib.go.x509.PublicKey
import rego4k.stdlib.go.x509.certificates.Certificate
import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.EdECPoint
import java.security.spec.EdECPublicKeySpec
import java.security.spec.MGF1ParameterSpec
import java.security.spec.NamedParameterSpec
import java.security.spec.PSSParameterSpec
import java.security.spec.RSAPublicKeySpec
import rego4k.optins.Rego4kVolatile

/** Go's `KeyUsageCertSign`. */
private const val KEY_USAGE_CERT_SIGN = 1 shl 5

/** A kind of key of Go's `PublicKeyAlgorithm`. */
private enum class KeyAlgorithm { RSA, DSA, ECDSA, ED25519, MLDSA }

/** A row of crypto/x509's `signatureAlgorithmDetails`: the key algorithm and the hash (a JDK name, or null for no hash). */
private class SignatureDetails(val keyAlgorithm: KeyAlgorithm, val hash: String?, val pss: Boolean = false)

/** The details of each Go `SignatureAlgorithm`. MD2WithRSA (1) is not in the table of Go. */
private val signatureDetails = mapOf(
    2 to SignatureDetails(KeyAlgorithm.RSA, "MD5"), 3 to SignatureDetails(KeyAlgorithm.RSA, "SHA-1"),
    4 to SignatureDetails(KeyAlgorithm.RSA, "SHA-256"), 5 to SignatureDetails(KeyAlgorithm.RSA, "SHA-384"),
    6 to SignatureDetails(KeyAlgorithm.RSA, "SHA-512"), 7 to SignatureDetails(KeyAlgorithm.DSA, "SHA-1"),
    8 to SignatureDetails(KeyAlgorithm.DSA, "SHA-256"), 9 to SignatureDetails(KeyAlgorithm.ECDSA, "SHA-1"),
    10 to SignatureDetails(KeyAlgorithm.ECDSA, "SHA-256"), 11 to SignatureDetails(KeyAlgorithm.ECDSA, "SHA-384"),
    12 to SignatureDetails(KeyAlgorithm.ECDSA, "SHA-512"), 13 to SignatureDetails(KeyAlgorithm.RSA, "SHA-256", pss = true),
    14 to SignatureDetails(KeyAlgorithm.RSA, "SHA-384", pss = true), 15 to SignatureDetails(KeyAlgorithm.RSA, "SHA-512", pss = true),
    16 to SignatureDetails(KeyAlgorithm.ED25519, null), 17 to SignatureDetails(KeyAlgorithm.MLDSA, null),
    18 to SignatureDetails(KeyAlgorithm.MLDSA, null), 19 to SignatureDetails(KeyAlgorithm.MLDSA, null),
)

/**
 * crypto/x509's `CheckSignatureFrom`: true if the [parent] can sign certificates and its key signed [child].
 * A v3 parent must have basic constraints, and a parent with basic constraints must be a CA. A parent with key usages
 * must have the usage to sign certificates.
 */
@Rego4kVolatile fun checkSignatureFrom(child: Certificate, parent: Certificate): Boolean {
    val extensions = parent.extensions
    if (parent.version == 3L && !extensions.basicConstraintsValid || extensions.basicConstraintsValid && !extensions.isCA) return false
    if (extensions.keyUsage != 0 && extensions.keyUsage and KEY_USAGE_CERT_SIGN == 0) return false
    val key = parent.publicKey ?: return false
    return checkSignature(child.signatureAlgorithm, child.rawTbsCertificate, child.signature, key)
}

/**
 * crypto/x509's `checkSignature` without SHA-1: true if [signature] is a signature of [signed] by the [key] with the
 * Go `SignatureAlgorithm` [algorithm]. Go rejects MD5 and SHA-1 as insecure. Go does not verify with a DSA key.
 * Java 21 has no ML-DSA, so this port does not verify an ML-DSA signature, but Go does.
 */
private fun checkSignature(algorithm: Int, signed: ByteArray, signature: ByteArray, key: PublicKey): Boolean {
    val details = signatureDetails[algorithm] ?: return false
    if (details.hash == "MD5" || details.hash == "SHA-1") return false
    return try {
        when (key) {
            is PublicKey.Rsa -> details.keyAlgorithm == KeyAlgorithm.RSA && rsaVerify(key, details, signed, signature)
            is PublicKey.Ecdsa -> details.keyAlgorithm == KeyAlgorithm.ECDSA &&
                ecdsaVerify(key, MessageDigest.getInstance(details.hash).digest(signed), signature)
            is PublicKey.Ed25519 -> details.keyAlgorithm == KeyAlgorithm.ED25519 && ed25519Verify(key, signed, signature)
            is PublicKey.Dsa, is PublicKey.MlDsa -> false
        }
    } catch (e: GeneralSecurityException) {
        false
    }
}

/**
 * crypto/rsa's `VerifyPKCS1v15` and `VerifyPSS` with a salt of the length of the hash. Go rejects a key below 1024
 * bits, an even modulus, and an exponent that is even, below 2 or above 2^31 - 1.
 */
private fun rsaVerify(key: PublicKey.Rsa, details: SignatureDetails, signed: ByteArray, signature: ByteArray): Boolean {
    if (key.n.bitLength() < 1024 || !key.n.testBit(0) || key.e < 2 || key.e % 2 == 0L || key.e > Int.MAX_VALUE) return false
    val hash = details.hash!!
    val verifier = if (details.pss) {
        Signature.getInstance("RSASSA-PSS").apply {
            setParameter(PSSParameterSpec(hash, "MGF1", MGF1ParameterSpec(hash), MessageDigest.getInstance(hash).digestLength, 1))
        }
    } else {
        Signature.getInstance(hash.replace("-", "") + "withRSA")
    }
    verifier.initVerify(KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(key.n, BigInteger.valueOf(key.e))))
    verifier.update(signed)
    return verifier.verify(signature)
}

/** crypto/ed25519's `Verify`. The key is the little-endian y coordinate, with the parity of x in the top bit. */
private fun ed25519Verify(key: PublicKey.Ed25519, signed: ByteArray, signature: ByteArray): Boolean {
    val littleEndian = key.key.reversedArray()
    val xOdd = littleEndian[0].toInt() and 0x80 != 0
    littleEndian[0] = (littleEndian[0].toInt() and 0x7f).toByte()
    val spec = EdECPublicKeySpec(NamedParameterSpec.ED25519, EdECPoint(xOdd, BigInteger(1, littleEndian)))
    val verifier = Signature.getInstance("Ed25519")
    verifier.initVerify(KeyFactory.getInstance("Ed25519").generatePublic(spec))
    verifier.update(signed)
    return verifier.verify(signature)
}
