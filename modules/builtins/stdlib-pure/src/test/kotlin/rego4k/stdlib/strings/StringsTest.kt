package rego4k.stdlib.strings

import rego4k.budgets.Budget
import rego4k.budgets.BudgetMeter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.values.Str

/** The tests of the functions of [Strings] that a user can call without the engine. */
class StringsTest {
    @Test
    fun `codePointIndexOf counts code points, not bytes`() {
        assertEquals(2, Strings.codePointIndexOf("héllo", "llo"))
        assertEquals(3, Strings.codePointIndexOf("héllo", "l", 3))
        assertEquals(-1, Strings.codePointIndexOf("héllo", "x"))
    }

    @Test
    fun `trim removes the runes of the cut set at the sides that it gets`() {
        assertEquals(Str("hi"), Strings.trim(Str("xyhiyx"), Str("xy"), left = true, right = true))
        assertEquals(Str("hiyx"), Strings.trim(Str("xyhiyx"), Str("xy"), left = true, right = false))
    }

    @Test
    fun `split with an empty separator gives each rune`() {
        assertEquals(listOf(Str("a"), Str("b")), Strings.split(Str("a,b"), Str(",")))
        assertEquals(listOf(Str("é"), Str("b")), Strings.split(Str("éb"), Str("")))
    }

    @Test
    fun `isGoSpace is true for the white space of Go`() {
        assertEquals(true, Strings.isGoSpace(' '.code))
        assertEquals(true, Strings.isGoSpace(0x85))
        assertEquals(false, Strings.isGoSpace('a'.code))
    }

    @Test
    fun `goReplace gives the first pattern the priority`() {
        assertEquals(Str("12c"), Strings.goReplace(Str("abc"), listOf(Str("a") to Str("1"), Str("b") to Str("2")), BudgetMeter(Budget.UNLIMITED)))
        assertEquals(Str("Xb"), Strings.goReplace(Str("ab"), listOf(Str("a") to Str("X"), Str("ab") to Str("Y")), BudgetMeter(Budget.UNLIMITED)))
    }
}
