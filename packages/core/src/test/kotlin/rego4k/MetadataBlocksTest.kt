package rego4k

import rego4k.parser.grammar.Parser
import rego4k.parser.grammar.MetadataBlocks
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.errors.RegoException
import rego4k.values.*

/** The tests of [MetadataBlocks]. Core has no YAML builtin, so the parser can read a `# METADATA` block only as a comment. */
class MetadataBlocksTest {
    private val builtins = Builtins.of(Builtin.Pure("equal", 2) { args -> Bool(args[0] == args[1]) })

    private val module = """
        package p

        # METADATA
        # title: Allow
        rule := rego.metadata.rule()

        chain := rego.metadata.chain()
    """.trimIndent()

    private fun compile(rego: Rego, source: String) = rego.compile(mapOf(RegoFileName("p.rego") to RegoFile(source)))

    @Test
    fun `with ANNOTATIONS, a block needs yaml unmarshal`() {
        val e = assertThrows<RegoException> { compile(Rego(builtins), module) }
        assertEquals(RegoException.PARSE, e.code)
    }

    @Test
    fun `with COMMENTS, a block is a comment, and the rules have no annotations`() {
        val policy = compile(Rego(builtins, parser = Parser(metadataBlocks = MetadataBlocks.COMMENTS)), module)
        assertEquals(Obj.EMPTY, policy.eval("data.p.rule"))
        assertEquals(Arr(listOf(Obj.of("path" to Arr(listOf(Str("p"), Str("chain")))))), policy.eval("data.p.chain"))
    }

    @Test
    fun `with COMMENTS, a block with an error is not an error`() {
        val blocks = "# METADATA\n# scope: rule\npackage p\n\n# METADATA\n# title: [\nallow := true\n"
        assertEquals(Bool.TRUE, compile(Rego(builtins, parser = Parser(metadataBlocks = MetadataBlocks.COMMENTS)), blocks).eval("data.p.allow"))
    }
}
