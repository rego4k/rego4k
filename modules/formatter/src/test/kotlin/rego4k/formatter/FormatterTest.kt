package rego4k.formatter

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.errors.RegoException
import rego4k.parser.grammar.MetadataBlocks
import rego4k.parser.grammar.Parser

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

    /** GHSA-hcw3-j74m-qc58: OPA's formatter moved a wildcard, which has no location in a generated AST, to the start. */
    @Test
    fun `the elements of an array keep their order`() {
        val source = "package a\n\np if {\n\t[\"foo\", _] = split(input.resource, \"/\")\n\t[x, \"b\", _, 1] = input.path\n}\n"
        assertEquals(source, Formatter.format(source))
    }

    @Test
    fun `the options of a module tell if it needs ref heads, and give its keywords`() {
        val parser = Parser(metadataBlocks = MetadataBlocks.COMMENTS)
        val v1 = moduleOptions(parser.parseModule("package a\np.q := 1\n", "a.rego"))
        assertEquals(false to KEYWORDS_V1, v1.refHeads to v1.keywords)
        val v2 = moduleOptions(parser.parseModule("package a\nimport rego.v2\np.q.r := 1\n", "a.rego"))
        assertEquals(true to KEYWORDS_V1 + setOf("and", "or"), v2.refHeads to v2.keywords)
    }

    @Test
    fun `a source that does not parse gives the error of the parser`() {
        assertThrows<RegoException> { Formatter.format("package a\np := \n") }
    }

    /** The fuzzer found this: a value in parentheses at the end of the source, without a line break, crashed the formatter. */
    @Test
    fun `a value in parentheses at the end of the source formats`() {
        assertEquals("package p\n\nr4 := 1 < 3\n", Formatter.format("package p\n\nr4 := (1 < 3)"))
    }
}
