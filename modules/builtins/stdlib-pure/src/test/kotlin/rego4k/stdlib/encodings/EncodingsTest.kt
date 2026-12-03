package rego4k.stdlib.encodings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.builtins.BuiltinException
import rego4k.values.Str

/** The tests of the functions of [Encodings] that a user can call without the engine. */
class EncodingsTest {
    @Test
    fun `decodeBase64 gives the string of the decoded bytes`() {
        assertEquals(Str("hi"), Encodings.decodeBase64(Base64.std, "aGk=".toByteArray()))
        assertThrows<BuiltinException> { Encodings.decodeBase64(Base64.std, "a".toByteArray()) }
    }

    @Test
    fun `hexDecode gives the error of Go for an odd length`() {
        assertEquals(Str("hi"), Encodings.hexDecode("6869".toByteArray()))
        val e = assertThrows<BuiltinException> { Encodings.hexDecode("686".toByteArray()) }
        assertEquals("encoding/hex: odd length hex string", e.message)
    }

    @Test
    fun `queryEscape escapes as Go's url QueryEscape`() {
        assertEquals("a+b%26c~", Encodings.queryEscape("a b&c~".toByteArray()))
    }
}
