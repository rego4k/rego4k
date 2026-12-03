package rego4k.stdlib.tokens

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.builtins.BuiltinException
import rego4k.values.Str
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** The tests of [encodeSign]. */
class TokenSigningTest {
    private val header = """{"alg":"HS256"}"""
    private val payload = """{"sub":"a"}"""
    private val jwk = Str("""{"kty":"oct","k":"c2VjcmV0"}""")

    @Test
    fun `encodeSign signs the header and the payload`() {
        val token = encodeSign(Str(header), Str(payload), jwk, randomSignatures = false)
        val encoder = Base64.getUrlEncoder().withoutPadding()
        val input = encoder.encodeToString(header.toByteArray()) + "." + encoder.encodeToString(payload.toByteArray())
        val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec("secret".toByteArray(), "HmacSHA256")) }
        assertEquals(input + "." + encoder.encodeToString(mac.doFinal(input.toByteArray())), token)
    }

    @Test
    fun `encodeSign rejects an algorithm that it does not know`() {
        val e = assertThrows<BuiltinException> { encodeSign(Str("""{"alg":"XX256"}"""), Str(payload), jwk, randomSignatures = false) }
        assertEquals("unknown JWS algorithm: XX256", e.message)
    }
}
