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
