package rego4k.yaml

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import rego4k.*
import rego4k.builtins.*
import rego4k.errors.RegoException
import rego4k.optins.Rego4kVolatile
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
        val policy = Rego(Builtins.yaml + Builtin.Pure("equal", 2) { args -> Bool(args[0] == args[1]) }).compile(mapOf(RegoFileName("p.rego") to RegoFile(module)))
        assertEquals(Bool.TRUE, policy.eval("data.p.allow"))
    }

    @Test
    fun `without yaml unmarshal, METADATA is a parse error that names the module to add`() {
        val e = assertThrows<RegoException> { Rego(Builtins.of(Builtin.Pure("equal", 2) { args -> Bool(args[0] == args[1]) })).compile(mapOf(RegoFileName("p.rego") to RegoFile(module))) }
        assertEquals("p.rego:3: rego_parse_error: METADATA needs the yaml.unmarshal builtin (rego4k-builtins-yaml), or MetadataBlocks.COMMENTS", e.fullMessage.lines().first())
    }

    @OptIn(Rego4kVolatile::class)
    @Test
    fun `unmarshal gives the value of the first document without the engine`() {
        assertEquals(Obj.of("a" to Arr(listOf(Num(1), Str("b")))), unmarshal(Str("a: [1, b]\n---\nc: 2")))
        assertEquals(Null, unmarshal(Str("")))
    }

    @Test
    fun `yaml unmarshal keeps numbers exact`() {
        assertEquals(Obj.of("n" to Num(java.math.BigInteger("12345678901234567890"))),
            Rego(Builtins.yaml).evalTerm("yaml.unmarshal(\"n: 12345678901234567890\")"))
    }

    /** OPA converts YAML to JSON text with Go's `encoding/json`. A bundle signature hashes this text of the numbers. */
    @ParameterizedTest(name = "{0} has the text {1}")
    @CsvSource(
        "1.0, 1", ".5, 0.5", "-.0, -0", "1e3, 1000", "1e20, 100000000000000000000", "1e21, 1e+21", "0.000001, 0.000001",
        "0.0000001, 1e-7", "12345678901234567890123, 1.2345678901234568e+22", "123456789.123456789, 123456789.12345679",
        "4.9e-324, 5e-324", "0x1F, 31", "18446744073709551615, 18446744073709551615", "18446744073709551616, 18446744073709552000",
    )
    fun `yaml unmarshal gives a number the text of Go's JSON`(yaml: String, text: String) {
        val document = Rego(Builtins.yaml).evalTerm("yaml.unmarshal(\"n: $yaml\")") as Obj
        assertEquals(text, (document["n"] as Num).text)
    }
}
