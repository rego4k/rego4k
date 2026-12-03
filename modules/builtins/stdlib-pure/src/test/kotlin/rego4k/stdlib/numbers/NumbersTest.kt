package rego4k.stdlib.numbers

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.values.Num
import java.math.BigDecimal

/** The tests of the conversions between a [Num] and the `big.Float` of Go in [Numbers]. */
class NumbersTest {
    @Test
    fun `a number and its float give the same number`() {
        val n = Num(BigDecimal("1.5"))
        assertEquals(n, Numbers.number(Numbers.float(n)))
    }

    @Test
    fun `the text -0 gives a negative zero, and a negative zero has the text -0`() {
        val zero = Numbers.float(Num(BigDecimal.ZERO, "-0"))
        assertEquals(true, zero.neg)
        assertEquals("-0", Numbers.number(zero).text)
    }
}
