package rego4k.debugger.signals

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** The tests of [packagePath]. */
class SourceFileTest {
    @Test
    fun `the package path comes from the tokens, also in a module that does not parse`() {
        assertEquals(listOf("a", "b", "c d"), packagePath("# a comment\npackage a.b[\"c d\"]\n\nallow if {"))
    }

    @Test
    fun `the path stops at the end of the line, and no package gives no path`() {
        assertEquals(listOf("a"), packagePath("package a\nb.c := 1"))
        assertEquals(emptyList<String>(), packagePath("allow := true"))
    }
}
