package rego4k.ast.traversals

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Term
import rego4k.ast.terms.text
import rego4k.parser.grammar.Parser

/** The tests of the walks of the AST that a tool can call: [parts], [nodes] and [callRefVars]. */
class TraversalsTest {
    private fun term(source: String): Term = (Parser().parseQuery(source).single().kind as TermExpr).term

    @Test
    fun `the parts of a term are the terms directly in it`() {
        assertEquals(listOf("data", "\"a\"", "x"), term("data.a[x]").parts().map { (it as Term).text() })
    }

    @Test
    fun `nodes gives each root, and then the nodes in it`() {
        assertEquals(listOf("[1, [2]]", "1", "[2]", "2"), nodes(listOf(term("[1, [2]]"))).map { (it as Term).text() }.toList())
    }

    @Test
    fun `callRefVars gives the vars in the ref paths of the nested calls`() {
        assertEquals(setOf("x"), callRefVars(term("[input.a[y], count(input.b[x])]")))
    }
}
