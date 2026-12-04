package rego4k.values

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal
import java.math.BigInteger

class KotlinDataTest {
    @Test
    fun `Kotlin data gives the value of each kind`() {
        val input = Value.of(
            mapOf(
                "null" to null, "bool" to true, "int" to 1, "long" to 2L, "double" to 0.1, "float" to 0.5f,
                "decimal" to BigDecimal("1.50"), "integer" to BigInteger.TEN, "string" to "a",
                "list" to listOf("b", 3), "set" to setOf("c"), "value" to Str("d"), 1 to "one",
            ),
        )
        val expected = Obj(
            listOf(
                Str("null") to Null, Str("bool") to Bool.TRUE, Str("int") to Num(1), Str("long") to Num(2),
                Str("double") to Num(BigDecimal("0.1")), Str("float") to Num(BigDecimal("0.5")),
                Str("decimal") to Num(BigDecimal("1.5")), Str("integer") to Num(10), Str("string") to Str("a"),
                Str("list") to Arr(listOf(Str("b"), Num(3))), Str("set") to SetV.of(Str("c")), Str("value") to Str("d"),
                Num(1) to Str("one"),
            ),
        )
        assertEquals(expected, input)
    }

    @Test
    fun `entries give the object of their map`() {
        val input = Value.of("user" to Value.of("name" to "alice", "roles" to setOf("viewer")), "method" to "GET", 1 to null)
        val expected = Value.of(mapOf("user" to mapOf("name" to "alice", "roles" to setOf("viewer")), "method" to "GET", 1 to null))
        assertEquals(expected, input)
    }

    @Test
    fun `one entry gives an object and no entries give the empty object`() {
        assertEquals(Obj.of("a" to Num(1)), Value.of("a" to 1))
        assertEquals(Obj.EMPTY, Value.of())
    }

    @Test
    fun `the last entry with a key wins`() {
        assertEquals(Obj.of("a" to Num(2)), Value.of("a" to 1, "a" to 2))
    }

    @Test
    fun `other data is not Kotlin data of a value`() {
        assertThrows<IllegalArgumentException> { Value.of(Any()) }
    }

    @Test
    fun `a value gives its Kotlin data`() {
        val value = Obj(listOf(Str("b") to Arr(listOf(Null, Bool.FALSE, Num(2))), Str("a") to SetV.of(Str("x")), Num(1) to Str("one")))
        assertEquals(mapOf(BigDecimal.ONE to "one", "a" to setOf("x"), "b" to listOf(null, false, BigDecimal(2))), value.toKotlin())
        assertEquals(listOf(BigDecimal.ONE, "a", "b"), (value.toKotlin() as Map<*, *>).keys.toList())
        assertEquals(value, Value.of(value.toKotlin()))
    }
}
