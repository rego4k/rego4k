package rego4k.examples.docs.builtins

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.errors.RegoException
import rego4k.values.Str
import rego4k.values.Value
import java.time.Instant

/** The programs of the docs page "Builtins" (`site/content/pages/docs/builtins.md`). */
class OwnBuiltinsTest {
    @Test
    fun `a policy calls a pure builtin of its own`() {
        assertEquals(Str("hello alice"), greeting(Value.of(mapOf("name" to "alice"))))
    }

    @Test
    fun `a provided builtin of its own reads the time of the query`() {
        assertTrue(officeOpen(Instant.parse("2026-01-15T10:00:00Z")))
        assertFalse(officeOpen(Instant.parse("2026-01-15T22:00:00Z")))
    }

    @Test
    fun `an engine with only the builtins of the bundle cannot call another builtin`() {
        val (builtins, rego) = onlyTheBuiltinsOfTheBundle()
        assertEquals(setOf("equal", "internal.member_2"), builtins)
        assertThrows<RegoException> { rego.evalTerm("count([1])") }
    }
}
