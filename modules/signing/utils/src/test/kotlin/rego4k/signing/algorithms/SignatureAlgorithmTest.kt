package rego4k.signing.algorithms

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec
import java.util.Base64

class SignatureAlgorithmTest {
    private val data = "the signed bytes".toByteArray()

    /** A private key and its public key as PEM, or a secret two times for `HS*`. */
    private fun keys(algorithm: SignatureAlgorithm): Pair<String, String> {
        if (algorithm.name.startsWith("HS")) return "secret" to "secret"
        val generator = when (algorithm.name.take(2)) {
            "RS", "PS" -> KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
            "ES" -> KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec(curves.getValue(algorithm.name))) }
            else -> KeyPairGenerator.getInstance("Ed25519")
        }
        val pair = generator.generateKeyPair()
        return pem("PRIVATE KEY", pair.private.encoded) to pem("PUBLIC KEY", pair.public.encoded)
    }

    private val curves = mapOf("ES256" to "secp256r1", "ES384" to "secp384r1", "ES512" to "secp521r1")

    private fun pem(type: String, der: ByteArray) =
        "-----BEGIN $type-----\n" + Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(der) + "\n-----END $type-----\n"

    @ParameterizedTest
    @EnumSource(SignatureAlgorithm::class)
    fun `each algorithm verifies its signature in each encoding, and not a signature of other data`(algorithm: SignatureAlgorithm) {
        val (private, public) = keys(algorithm)
        for (encoding in SignatureEncoding.entries) {
            val signature = algorithm.sign(private, data, encoding)
            assertTrue(algorithm.verify(public, data, signature, encoding), "$encoding")
            assertFalse(algorithm.verify(public, "other bytes".toByteArray(), signature, encoding), "$encoding")
        }
    }

    @Test
    fun `an ECDSA signature has r and s with a fixed length in a JWS, and a DER sequence in DER`() {
        val (private, public) = keys(SignatureAlgorithm.ES256)
        val jws = SignatureAlgorithm.ES256.sign(private, data, SignatureEncoding.JWS)
        val der = SignatureAlgorithm.ES256.sign(private, data, SignatureEncoding.DER)
        assertEquals(64, jws.size)
        assertEquals(0x30, der[0].toInt())
        assertFalse(SignatureAlgorithm.ES256.verify(public, data, der, SignatureEncoding.JWS))
        assertFalse(SignatureAlgorithm.ES256.verify(public, data, jws, SignatureEncoding.DER))
    }

    @Test
    fun `the JWS form and the DER form of an ECDSA signature convert to each other`() {
        val (private, public) = keys(SignatureAlgorithm.ES384)
        val der = SignatureAlgorithm.ES384.sign(private, data, SignatureEncoding.DER)
        val jws = SignatureAlgorithm.ES384.jwsSignature(der)
        assertEquals(96, jws.size)
        assertTrue(SignatureAlgorithm.ES384.verify(public, data, jws, SignatureEncoding.JWS))
        assertTrue(SignatureAlgorithm.ES384.verify(public, data, SignatureAlgorithm.ES384.derSignature(jws), SignatureEncoding.DER))
    }
}
