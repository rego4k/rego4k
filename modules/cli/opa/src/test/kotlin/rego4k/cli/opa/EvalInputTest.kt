package rego4k.cli.opa

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.cli.Cli
import rego4k.cli.Console
import rego4k.full.stdlib
import rego4k.re2.Re2Engine
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.PrintStream

/** The encodings of the input of `eval`. The outputs come from OPA 1.23.0. */
class EvalInputTest {
    private val cli = Cli(opaCommands(Rego(Builtins.stdlib(Re2Engine))))

    /** The output and the errors of `eval` with the [input]. */
    private fun evaluate(input: ByteArray): String {
        val out = ByteArrayOutputStream()
        val stream = PrintStream(out, true, Charsets.UTF_8)
        cli.run(listOf("eval", "-I", "-f", "raw", "input"), Console(stream, stream, ByteArrayInputStream(input)))
        return out.toString(Charsets.UTF_8).trim()
    }

    /** PowerShell writes a byte order mark, with UTF-8 (#6988) or with UTF-16 (#6096). */
    @Test
    fun `an input can have a byte order mark`() {
        val json = "﻿{\"date\": \"\\/Date(1)\\/\"}"
        for (charset in listOf(Charsets.UTF_8, Charsets.UTF_16LE, Charsets.UTF_16BE)) {
            assertEquals("""{"date":"/Date(1)/"}""", evaluate(json.toByteArray(charset)), charset.name())
        }
    }

    @Test
    fun `an input can be YAML`() {
        assertEquals("""{"a":1}""", evaluate("a: 1\n".toByteArray()))
        assertEquals("unable to parse input: yaml: line 1: did not find expected node content", evaluate("a: [".toByteArray()))
    }
}
