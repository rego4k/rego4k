package rego4k.signing.keys

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.security.KeyPairGenerator
import java.util.Base64

/** The tests of [Pem.block], [Pem.x509PublicKey], [Pem.pkcs8PrivateKey] and [Der.readAll]. */
class PemTest {
    private val pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()

    @Test
    fun `block gives the type and the bytes of the first valid block, after the text before it`() {
        val pem = "text\n-----BEGIN PUBLIC KEY-----\n" + Base64.getEncoder().encodeToString(pair.public.encoded) + "\n-----END PUBLIC KEY-----\n"
        val (type, der) = Pem.block(pem)
        assertEquals("PUBLIC KEY", type)
        assertArrayEquals(pair.public.encoded, der)
    }

    @Test
    fun `the DER of a key gives the key`() {
        assertEquals(pair.public, Pem.x509PublicKey(pair.public.encoded))
        assertArrayEquals(pair.private.encoded, Pem.pkcs8PrivateKey(pair.private.encoded).encoded)
    }

    @Test
    fun `readAll gives each DER value of the bytes`() {
        val values = Der.readAll(Der.encode(Der.INTEGER, byteArrayOf(1)) + Der.encode(Der.NULL, ByteArray(0)))
        assertEquals(listOf(Der.INTEGER, Der.NULL), values.map { it.tag })
    }
}
