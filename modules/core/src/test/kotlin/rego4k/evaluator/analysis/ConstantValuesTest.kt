package rego4k.evaluator.analysis

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import rego4k.ast.exprkinds.TermExpr
import rego4k.parser.grammar.Parser
import rego4k.values.*

/** The tests of [groundValue]. */
class ConstantValuesTest {
    private fun term(source: String) = (Parser().parseQuery(source).single().kind as TermExpr).term

    @Test
    fun `the ground value of a collection of constants is its value`() {
        assertEquals(Arr(listOf(Num(1), Obj.of("a" to SetV(listOf(Num(2)))))), groundValue(term("[1, {\"a\": {2}}]")))
    }

    @Test
    fun `a scalar, and a collection with a var, have no ground value`() {
        assertNull(groundValue(term("1")))
        assertNull(groundValue(term("[1, x]")))
    }
}
