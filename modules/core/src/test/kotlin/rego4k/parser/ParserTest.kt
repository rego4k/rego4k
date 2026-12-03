package rego4k.parser

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.errors.ParserErrorDetail
import rego4k.errors.RegoException
import rego4k.parser.grammar.MetadataBlocks
import rego4k.parser.grammar.Parser
import rego4k.values.Bool
import rego4k.values.Obj

class ParserTest {
    @Test
    fun `a Rego uses the parser that it gets, for example a decorator`() {
        val parser = Parser()
        val parsed = mutableListOf<String>()
        val logged = object : Parser by parser {
            override fun parseModule(source: String, file: String) = parser.parseModule(source, file).also { parsed += file }
            override fun parseQuery(source: String) = parser.parseQuery(source).also { parsed += source }
        }
        val policy = Rego(parser = logged).compile(mapOf(RegoFileName("p.rego") to RegoFile("package p\n\nallow := true\n")))
        assertEquals(Bool.TRUE, policy.eval("data.p.allow"))
        assertEquals(listOf("p.rego", "__result__ = (data.p.allow)"), parsed)
    }

    @Test
    fun `two parsers are equal if they have the same option and call the same builtins`() {
        val yaml = Builtins.of(Builtin.Pure("yaml.unmarshal", 1) { Obj.EMPTY })
        val other = Builtins.of(Builtin.Pure("yaml.unmarshal", 1) { Obj.EMPTY })
        assertEquals(Parser(yaml), Parser(yaml))
        assertNotEquals(Parser(yaml), Parser(other))
        assertEquals(Parser(yaml, MetadataBlocks.COMMENTS), Parser(other, MetadataBlocks.COMMENTS))
    }

    /** As in `opa parse`: the line of a parse error has its tabs, and the index counts the bytes. The details have no tabs. */
    @Test
    fun `a parse error has the line of the error and the index of the error in the line`() {
        val error = assertThrows<RegoException> { Parser().parseModule("package p\n\nallow if {\n\tx := \"é\" ]\n}\n", "p.rego") }
        assertEquals(ParserErrorDetail("\tx := \"é\" ]", 11), error.parserDetail)
        assertEquals("\tx := \"é\" ]\n\t          ^", error.details)
    }
}
