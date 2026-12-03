package rego4k.stdlib.conversions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.builtins.OperandTypeException
import rego4k.values.Num
import java.math.BigDecimal

/** The tests of [Conversions.parseNumber]. */
class ConversionsTest {
    @Test
    fun `parseNumber reads the syntax of Go's ParseFloat, and keeps the text`() {
        val hex = Conversions.parseNumber("0x1p-2")
        assertEquals(Num(BigDecimal("0.25")), hex)
        assertEquals("0x1p-2", hex.text)
        assertEquals(Num(1000), Conversions.parseNumber("1_000"))
    }

    @Test
    fun `parseNumber rejects infinity`() {
        assertThrows<OperandTypeException> { Conversions.parseNumber("Inf") }
    }
}
