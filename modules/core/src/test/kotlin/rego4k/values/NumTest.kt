package rego4k.values

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.math.BigInteger

class NumTest {
    private fun num(text: String) = Num(BigDecimal(text), text)

    @Test
    fun `toIntOrNull gives the integers from the minimum to the maximum of int32`() {
        val max = BigInteger.valueOf(Int.MAX_VALUE.toLong())
        val min = BigInteger.valueOf(Int.MIN_VALUE.toLong())
        assertEquals(Int.MAX_VALUE, Num(max).toIntOrNull())
        assertEquals(null, Num(max + BigInteger.ONE).toIntOrNull())
        assertEquals(Int.MIN_VALUE, Num(min).toIntOrNull())
        assertEquals(null, Num(min - BigInteger.ONE).toIntOrNull())
        assertEquals(null, num("1.5").toIntOrNull())
    }

    @Test
    fun `toInt64OrNull gives the integers from the minimum to the maximum of int64`() {
        assertEquals(Long.MAX_VALUE, num("9223372036854775807").toInt64OrNull())
        assertEquals(null, num("9223372036854775808").toInt64OrNull())
        assertEquals(Long.MIN_VALUE, num("-9223372036854775808").toInt64OrNull())
        assertEquals(null, num("-9223372036854775809").toInt64OrNull())
    }

    @Test
    fun `toInt64OrNull reads at most 19 characters after the sign, as OPA's util Atoi64 does`() {
        assertEquals(1L, num("0000000000000000001").toInt64OrNull())
        assertEquals(null, num("00000000000000000001").toInt64OrNull())
        assertEquals(-1L, num("-0000000000000000001").toInt64OrNull())
        assertEquals(null, num("-00000000000000000001").toInt64OrNull())
        assertEquals(1L, num("+1.0").toInt64OrNull())
        assertEquals(null, num("1e0").toInt64OrNull())
        assertEquals(null, num("1.5").toInt64OrNull())
    }
}
