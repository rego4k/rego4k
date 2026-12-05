package rego4k.sources

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import rego4k.errors.RegoException
import rego4k.sources.lazies.LazyDocument
import rego4k.sources.reads.ReadRecord
import rego4k.values.*

/** An [ErrorHandling] decides what a policy sees when a source fails, and the record shows it. */
class ErrorHandlingTest {
    private val failing = Source { path -> if (path.isEmpty()) Node.Object { setOf(Str("a")) } else error("no connection") }
    private val record = ReadRecord()

    private fun a(handling: ErrorHandling): Value? = (LazyDocument(failing.onError(handling), "input", record).value as Obj)["a"]

    @Test
    fun `an error can stop the query, or give a default, no value or the value of another source`() {
        assertThrows(RegoException::class.java) { a(ErrorHandling.FAIL) }
        assertEquals(Num(1), a(ErrorHandling.default(Num(1))))
        assertNull(a(ErrorHandling.ABSENT))
        assertEquals(Num(2), a(ErrorHandling.fallback(ValueSource(Value.of("a" to 2)))))
    }

    @Test
    fun `the longest path decides the handling`() {
        val handling = ErrorHandling.byPath(mapOf(emptyList<Value>() to ErrorHandling.default(Num(1)), listOf(Str("a")) to ErrorHandling.ABSENT))
        assertNull(a(handling))
        assertThrows(RegoException::class.java) { a(ErrorHandling.byPath(mapOf(listOf(Str("b")) to ErrorHandling.ABSENT))) }
    }

    @Test
    fun `the record marks a value that a handling gave`() {
        a(ErrorHandling.ABSENT)
        assertEquals(listOf(listOf<Value>() to false, listOf(Str("a")) to true), record.compact().map { it.path to it.recovered })
    }
}
