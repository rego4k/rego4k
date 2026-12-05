package rego4k.descriptions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.encodings.JsonReader
import rego4k.full.stdlib
import rego4k.re2.Re2Engine
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Obj
import rego4k.values.Str
import java.io.File
import java.util.concurrent.TimeUnit

/** The opa binary in `OPA_BIN` or in `.bench-tools/opa`. A test that needs it does not run without it. */
val opa = File(System.getenv("OPA_BIN") ?: "../../../.bench-tools/opa")

/** The builtins of OPA, as `opa capabilities --current` gives them. */
fun opaBuiltins(): List<Obj> {
    val process = ProcessBuilder(opa.absolutePath, "capabilities", "--current").redirectErrorStream(true).start()
    val text = process.inputStream.bufferedReader().readText()
    check(process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0) { "opa capabilities failed: $text" }
    return ((JsonReader.parse(text) as Obj)["builtins"] as Arr).items.map { it as Obj }
}

/** rego4k has each builtin of OPA, without the deprecated ones. Rego v1 rejects those. The home page gives the number. */
class OpaBuiltinsTest {
    private val builtins = Builtins.stdlib(Re2Engine)

    /** The builtins that are a part of the language: rego4k's compiler and evaluator have them. */
    private val language = setOf("assign", "eq", "print", "internal.print", "internal.template_string")

    @Test
    fun `rego4k has the 196 builtins of OPA that are not deprecated`() {
        assumeTrue(opa.canExecute(), "no opa binary")
        val current = opaBuiltins().filter { it["deprecated"] != Bool.TRUE }.map { (it["name"] as Str).value }.toSet()
        assertEquals(language, current - builtins.types.keys)
        assertEquals(196, current.size)
    }

    @Test
    fun `the builtins of the language work`() {
        val source = "package p\n\nr if {\n\tassign(x, 1)\n\teq(x, 1)\n\tprint(x)\n\t\$\"{x}\" == \"1\"\n}\n"
        assertTrue(Rego(builtins).compile(mapOf(RegoFileName("p.rego") to RegoFile(source))).allowed("data.p.r", Obj.of()))
    }
}
