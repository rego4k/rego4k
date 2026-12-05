package rego4k.values

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** A collection that holds a lazy value does not read the value before a caller needs its content. */
class DeferredTest {
    /** A lazy object with the entries of [content]. It counts the reads of its entries. */
    private class Counting(private val content: Obj) : Obj() {
        var reads = 0
        override val entries: Set<Map.Entry<Value, Value>> get() = content.entries.also { reads++ }
    }

    private val plain = Obj.of("name" to Str("alice"), "age" to Num(30))

    @Test
    fun `a collection does not read a lazy element when it is made`() {
        val lazy = Counting(plain)
        val nested = Arr(Obj.of("users" to Arr(lazy, Num(1))))
        assertTrue(nested.deferred)
        assertEquals(0, lazy.reads)
        assertFalse(Arr(plain).deferred)
    }

    @Test
    fun `a collection with a lazy element is equal to the plain collection, and has its hash`() {
        for (wrap in listOf<(Value) -> Value>({ it }, { Arr(it, Num(1)) }, { SetV.of(it) }, { Obj.of("user" to it) })) {
            val lazy = wrap(Counting(plain))
            assertEquals(wrap(plain), lazy)
            assertEquals(lazy, wrap(plain))
            assertEquals(wrap(plain).hashCode(), lazy.hashCode())
            assertNotEquals(wrap(Obj.of("name" to Str("bob"), "age" to Num(30))), lazy)
        }
    }
}
