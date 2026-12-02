package rego4k.values

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/**
 * The hash of a value. Equal values must have equal hashes. Distinct values must have a spread of hashes, else each
 * hash map and hash set of values is slow. A constant hash obeys the first rule, so only the spread test finds it.
 */
class HashCodeTest {
    private fun assertEqualHashes(vararg values: Value) {
        for (v in values) {
            assertEquals(values[0], v)
            assertEquals(values[0].hashCode(), v.hashCode(), "the hash of $v")
        }
    }

    /** Each of the [values] is distinct, so each must have its own hash. */
    private fun assertSpread(values: List<Value>) {
        assertEquals(values.size, values.toSet().size, "the values must be distinct")
        assertEquals(values.size, values.map { it.hashCode() }.toSet().size, "the hashes of $values")
    }

    private val numbers = (1..8).map { Num(it) }

    @Test
    fun `equal values have equal hashes`() {
        assertEqualHashes(Num(1), Num(BigDecimal("1.0"), "1.0"), Num(1.0), Num(1L))
        assertEqualHashes(Num(100), Num(BigDecimal("1E2"), "1E2"))
        assertEqualHashes(Bool(true), Bool.TRUE)
        assertEqualHashes(Str("é"), Str(byteArrayOf(0xc3.toByte(), 0xa9.toByte())))
        assertEqualHashes(Arr(Num(1), Str("a")), Arr(listOf(Num(BigDecimal("1.0")), Str("a"))))
        assertEqualHashes(Obj.of("a" to Num(1), "b" to Num(2)), Obj.of("b" to Num(2), "a" to Num(BigDecimal("1.0"))))
        assertEqualHashes(SetV.of(Num(1), Num(2)), SetV.of(Num(2), Num(1)))
    }

    @Test
    fun `distinct values have distinct hashes`() {
        assertSpread(numbers)
        assertSpread(listOf(Bool.TRUE, Bool.FALSE))
        assertSpread(numbers.map { Str(it.text) })
        assertSpread(numbers.map { Arr(it) })
        assertSpread(numbers.map { Obj.of("a" to it) })
        assertSpread(numbers.map { SetV.of(it) })
    }
}
