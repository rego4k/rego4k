package rego4k.formatter

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.errors.RegoException

/** The formatter on small modules. Each expected text is the output of `opa fmt` of OPA 1.23.0. */
class FormatterTest {
    @Test
    fun `the formatter sorts the imports, keeps the comments and the line breaks, and removes future imports after rego v1`() {
        val source = """
            package app.authz
            import rego.v1
            import data.lib.roles as r # the roles
            import future.keywords.in

            # Allow the admins.
            default allow := false
            allow if { r.admin[input.user]
                count(input.groups) > 0 }
            grade(score) := "A" if score >= 90
            else := "B" if { score >= 80 } else := "C"
            names := [n | some n in input.names; startswith(n, "a")]
            point := {"x": 1,
              "y": 2}
        """.trimIndent() + "\n"
        val expected = """
            package app.authz

            import data.lib.roles as r # the roles
            import rego.v1

            # Allow the admins.
            default allow := false

            allow if {
            	r.admin[input.user]
            	count(input.groups) > 0
            }

            grade(score) := "A" if score >= 90

            else := "B" if score >= 80

            else := "C"

            names := [n | some n in input.names; startswith(n, "a")]
            point := {
            	"x": 1,
            	"y": 2,
            }
        """.trimIndent() + "\n"
        assertEquals(expected, Formatter.format(source))
    }

    @Test
    fun `a ref head is written as a ref only if a rule of the module needs it`() {
        assertEquals("package a\n\np[\"q\"] := 1\n", Formatter.format("package a\np.q := 1\n"))
        assertEquals("package a\n\np.q := 1\ns.t contains 1\n", Formatter.format("package a\np.q := 1\ns.t contains 1\n"))
    }

    @Test
    fun `a collection on more lines gets one element on each line, with its comment`() {
        assertEquals("package a\n\np := [\n\t1, # one\n\t2,\n]\n", Formatter.format("package a\np := [1, # one\n2]\n"))
    }

    @Test
    fun `a source that does not parse gives the error of the parser`() {
        assertThrows<RegoException> { Formatter.format("package a\np := \n") }
    }
}
