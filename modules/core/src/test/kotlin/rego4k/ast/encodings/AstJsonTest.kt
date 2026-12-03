package rego4k.ast.encodings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.ast.Rule
import rego4k.ast.terms.Var
import rego4k.encodings.JsonReader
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

    /** The JSON of `opa parse --format json` of OPA 1.23.0 for these rules. */
    @Test
    fun `a rule of a set, a ref head, some in, an object and a wildcard give OPA's JSON`() {
        val source = "package p\n\ns contains x if some x in input.xs\n\nq[x] if x := input.y\n\nr := {\"b\": 1, \"a\": [1]}\n\nt if input.xs[_]\n"
        val rules = (astJson.module(Parser(metadataBlocks = MetadataBlocks.COMMENTS).parseModule(source, "p.rego")) as Obj)[Str("rules")]
        val opa = """[{"head":{"name":"s","ref":[{"type":"var","value":"s"}],"key":{"type":"var","value":"x"}},"body":[{"index":0,"terms":{"symbols":[{"type":"call","value":[{"type":"ref","value":[{"type":"var","value":"internal"},{"type":"string","value":"member_2"}]},{"type":"var","value":"x"},{"type":"ref","value":[{"type":"var","value":"input"},{"type":"string","value":"xs"}]}]}]}}]},{"head":{"ref":[{"type":"var","value":"q"},{"type":"var","value":"x"}],"key":{"type":"var","value":"x"},"value":{"type":"boolean","value":true}},"body":[{"index":0,"terms":[{"type":"ref","value":[{"type":"var","value":"assign"}]},{"type":"var","value":"x"},{"type":"ref","value":[{"type":"var","value":"input"},{"type":"string","value":"y"}]}]}]},{"head":{"name":"r","ref":[{"type":"var","value":"r"}],"value":{"type":"object","value":[[{"type":"string","value":"a"},{"type":"array","value":[{"type":"number","value":1}]}],[{"type":"string","value":"b"},{"type":"number","value":1}]]},"assign":true},"body":[{"index":0,"generated":true,"terms":{"type":"boolean","value":true}}]},{"head":{"name":"t","ref":[{"type":"var","value":"t"}],"value":{"type":"boolean","value":true}},"body":[{"index":0,"terms":{"type":"ref","value":[{"type":"var","value":"input"},{"type":"string","value":"xs"},{"type":"var","value":"${'$'}0"}]}}]}]"""
        assertEquals(JsonReader.parse(opa), rules)
    }
}
