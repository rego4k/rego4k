package rego4k.ast.encodings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.ast.Rule
import rego4k.ast.terms.Var
import rego4k.parser.grammar.MetadataBlocks
import rego4k.parser.grammar.Parser
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str

/** The tests of the parts of [AstJson]: a term, a body and a rule give the same JSON as in the JSON of their module. */
class AstJsonTest {
    private val astJson = AstJson(notNodes = false)
    private val module = Parser(metadataBlocks = MetadataBlocks.COMMENTS).parseModule("package p\n\nallow if input.x == 1\n", "p.rego")
    private val rule = module.rules.single()

    @Test
    fun `a var has the type var`() {
        assertEquals(Obj.of("type" to Str("var"), "value" to Str("x")), astJson.term(Var("x")))
    }

    @Test
    fun `a rule and its body give the JSON of the module`() {
        val rules = (astJson.module(module) as Obj)[Str("rules")] as Arr
        val ruleJson = astJson.rule(rule)
        assertEquals(rules[0], ruleJson)
        assertEquals((ruleJson as Obj)[Str("body")], astJson.body((rule as Rule.Defined).body))
    }
}
