package rego4k.values

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StrTest {
    private fun str(vararg bytes: Int) = Str(ByteArray(bytes.size) { bytes[it].toByte() })

    @Test
    fun `each lead byte from 0xE1 to 0xEF starts a sequence of 3 bytes`() {
        val first = str(0xE1, 0x80, 0x80)
        assertTrue(first.isValidUtf8)
        assertEquals("က", first.value)
        val last = str(0xEF, 0xBF, 0xBF)
        assertTrue(last.isValidUtf8)
        assertEquals("￿", last.value)
    }
}
