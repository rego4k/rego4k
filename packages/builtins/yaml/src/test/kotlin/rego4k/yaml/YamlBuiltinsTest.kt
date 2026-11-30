package rego4k.yaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.*
import rego4k.builtins.*
import rego4k.errors.RegoException
import rego4k.values.*

class YamlBuiltinsTest {
    private val module = """
        package p

        # METADATA
        # title: Allow admins
        allow if rego.metadata.rule().title == "Allow admins"
    """.trimIndent()

    @Test
    fun `the parser reads METADATA with yaml unmarshal`() {
        val policy = Rego(Builtins.yaml + Builtin("equal", 2) { args -> Bool(args[0] == args[1]) }).compile(mapOf(RegoFileName("p.rego") to RegoFile(module)))
        assertEquals(Bool.TRUE, policy.eval("data.p.allow"))
    }

    @Test
    fun `without yaml unmarshal, METADATA is a parse error that names the module to add`() {
        val e = assertThrows<RegoException> { Rego(Builtins.of(Builtin("equal", 2) { args -> Bool(args[0] == args[1]) })).compile(mapOf(RegoFileName("p.rego") to RegoFile(module))) }
        assertEquals("p.rego:3: rego_parse_error: METADATA needs the yaml.unmarshal builtin (rego4k-builtins-yaml)", e.fullMessage)
    }

    @Test
    fun `yaml unmarshal keeps numbers exact`() {
        assertEquals(Obj.of("n" to Num(java.math.BigInteger("12345678901234567890"))),
            Rego(Builtins.yaml).evalTerm("yaml.unmarshal(\"n: 12345678901234567890\")"))
    }
}
