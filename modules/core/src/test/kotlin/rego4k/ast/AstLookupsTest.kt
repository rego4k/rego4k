package rego4k.ast

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.sources.Location
import rego4k.ast.sources.compareLocations
import rego4k.ast.terms.isConstant
import rego4k.parser.grammar.Parser

/** The tests of the lookups on the AST that a tool can call: [isConstant] and [compareLocations]. */
class AstLookupsTest {
    private fun term(source: String) = (Parser().parseQuery(source).single().kind as TermExpr).term

    @Test
    fun `a term is constant if it has no var, ref, call or comprehension`() {
        assertEquals(listOf(true, true, false, false), listOf("1", "[1, {\"a\": {2}}]", "[1, x]", "[count([])]").map { term(it).isConstant })
    }

    @Test
    fun `locations compare by file, row and column, and a null location comes last`() {
        val locations = listOf(null, Location("b.rego", 1, 1), Location("a.rego", 2, 1), Location("a.rego", 1, 5))
        assertEquals(listOf(Location("a.rego", 1, 5), Location("a.rego", 2, 1), Location("b.rego", 1, 1), null), locations.sortedWith(::compareLocations))
    }
}
