package rego4k.stdlib.units

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.builtins.BuiltinException
import rego4k.values.Num
import rego4k.values.Str
import java.math.BigDecimal

/** The tests of [Units.parse] and [Units.parseBytes]. */
class UnitsTest {
    @Test
    fun `parse reads SI and binary units`() {
        assertEquals(Num(1500), Units.parse(Str("1.5K")))
        assertEquals(Num(1024), Units.parse(Str("1Ki")))
        assertEquals(Num(BigDecimal("0.0010000000")), Units.parse(Str("1m")))
    }

    @Test
    fun `parseBytes gives an integer`() {
        assertEquals(Num(1024), Units.parseBytes("1KiB"))
        assertEquals(Num(1500), Units.parseBytes("1.5kb"))
        val e = assertThrows<BuiltinException> { Units.parseBytes("1 kb") }
        assertEquals("units.parse_bytes: spaces not allowed in resource strings", e.message)
    }
}
