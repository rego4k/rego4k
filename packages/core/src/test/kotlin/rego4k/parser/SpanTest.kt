package rego4k.parser

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.ast.sources.Span
import rego4k.parser.grammar.RegoParser

class SpanTest {
    private val source = """
        # A comment before the package.
        package app

        import data.lib.roles as r

        # A comment before the rule.
        default allow := false

        allow if {
            r.admin
        } else := true if {
            input.override
        }
    """.trimIndent()

    private val module = RegoParser.parseModule(source)

    private fun text(span: Span?) = source.substring(span!!.start, span.end)

    @Test
    fun `each part of a rule head and of a package path has a location with its text`() {
        val parsed = RegoParser.parseModule("package app.authz[\"x\"]\n\nusers.admin[name] := true if name := \"a\"\n")
        val pkg = parsed.pkg
        assertEquals(listOf("app.authz[\"x\"]", "app", "authz", "\"x\""), (listOf(pkg, pkg.head) + pkg.path).map { it.location!!.text.toString() })
        val head = parsed.rules.single().head.ref
        assertEquals(listOf("users.admin[name]", "users", "admin", "name"), (listOf(head, head.head) + head.path).map { it.location!!.text.toString() })
        assertEquals(listOf(3, 1), listOf(head.head.location!!.row, head.head.location!!.col))
    }

    @Test
    fun `the span of the package declaration is the declaration only`() {
        assertEquals("package app", text(module.packageSpan))
    }

    @Test
    fun `the span of an import is the declaration only`() {
        assertEquals("import data.lib.roles as r", text(module.imports.single().span))
    }

    @Test
    fun `the span of a rule does not include the comments before it`() {
        assertEquals("default allow := false", text(module.rules[0].span))
    }

    @Test
    fun `the span of a rule includes its else branches`() {
        assertEquals("allow if {\n    r.admin\n} else := true if {\n    input.override\n}", text(module.rules[1].span))
    }
}
