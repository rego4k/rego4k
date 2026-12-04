package rego4k.examples.docs.queries

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.values.Num
import rego4k.values.SetV
import rego4k.values.Str
import java.time.Instant

/** The programs of the docs page "Queries and results" (`site/content/pages/docs/queries.md`). */
class QueriesTest {
    @Test
    fun `each form gives the result of the query`() {
        val (allowed, reasons, solutions, again) = forms()
        assertEquals(true, allowed)
        assertEquals(SetV.of(Str("the user is not an admin")), reasons)
        assertEquals(listOf(mapOf("reason" to Str("the user is not an admin"))), solutions)
        assertEquals(true, again)
    }

    @Test
    fun `the result has the values and the provided values that the query read`() {
        val time = Instant.parse("2026-01-15T09:30:00Z")
        val (values, provided, reproducible) = resultAt(time)
        assertEquals(listOf(listOf(Num(9))), values)
        assertEquals(time, provided.time)
        assertTrue(reproducible)
    }

    @Test
    fun `a builtin error makes the value undefined, unless the errors are strict`() {
        val (undefined, error) = builtinError()
        assertNull(undefined)
        assertEquals("eval_builtin_error", error.code)
    }

    @Test
    fun `a query that uses more than its budget stops with OPA's error of a cancelled query`() {
        val (error, three) = budgetExceeded()
        assertEquals("eval_cancel_error", error.code)
        assertEquals("caller cancelled query execution: the evaluation used more than 1000000 steps", error.message)
        assertEquals(Num(3), three)
    }

    @Test
    fun `the explanation shows that the rule index matched no rule`() {
        val lines = explanation()
        assertTrue(lines.first().endsWith("Enter data.authz.allow = _"), lines.first())
        assertTrue(lines.any { it.endsWith("Index data.authz.allow (matched 0 rules, early exit)") }, lines.joinToString("\n"))
    }
}
