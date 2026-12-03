package rego4k.parser

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.sources.Location
import rego4k.ast.terms.Call
import rego4k.errors.RegoException
import rego4k.parser.grammar.Parser
import org.junit.jupiter.api.assertThrows

/** The locations that the parser gives to the nodes. They are the locations of OPA's parser, as `opa parse --json-include locations` shows them. */
class LocationTest {
    private fun parse(source: String) = Parser().parseModule(source, "p.rego")

    private fun short(l: Location?) = "${l!!.row}:${l.col} ${l.text}"

    @Test
    fun `a column counts the code points of the row, as OPA does`() {
        val rule = parse("package p\n\nq := \"😀\" if { y := 1 }\n").rules.single() as rego4k.ast.Rule.Defined
        val assign = (rule.body.single().kind as TermExpr).term as Call
        assertEquals("3:15 y", short(assign.args[0].location))
    }

    @Test
    fun `the column of a parse error counts the code points of the row`() {
        val e = assertThrows<RegoException> { parse("package p\n\nq := \"😀\" + ]\n") }
        assertEquals(12, e.errors.first().location!!.col)
    }
}
