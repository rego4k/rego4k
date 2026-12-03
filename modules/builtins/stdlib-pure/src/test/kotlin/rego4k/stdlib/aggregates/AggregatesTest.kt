package rego4k.stdlib.aggregates

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.values.*

/** The tests of the functions of [Aggregates] that a user can call without the engine. */
class AggregatesTest {
    @Test
    fun `sumOf and productOf use the arithmetic of OPA`() {
        assertEquals(Num(3), Aggregates.sumOf(listOf(Num(1), Num(2))))
        assertEquals(Num(6), Aggregates.productOf(listOf(Num(2), Num(3))))
        assertEquals(Num(0), Aggregates.sumOf(emptyList()))
    }

    @Test
    fun `memberOf finds an element of an array or a set, and a value of an object`() {
        assertEquals(true, Aggregates.memberOf(Num(1), Arr(listOf(Num(1)))))
        assertEquals(true, Aggregates.memberOf(Str("v"), Obj.of("k" to Str("v"))))
        assertEquals(false, Aggregates.memberOf(Str("k"), Obj.of("k" to Str("v"))))
        assertEquals(false, Aggregates.memberOf(Num(1), Num(1)))
    }
}
