package rego4k.httpsend

import org.http4k.server.SunHttp
import org.http4k.server.asServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestFactory
import rego4k.builtins.Builtins
import rego4k.encodings.JsonReader
import rego4k.values.*
import java.io.File
import java.nio.file.Files

/**
 * OPA gives the results of the cases of `http-send.yaml`, with the [testApp] on a server on localhost. The test needs the
 * opa binary in `OPA_BIN` or in `.bench-tools/opa`. Without it, the test does not run. If a result is not OPA's, the
 * message of the failure has OPA's result in the format of the YAML file. The builtin also has the description of OPA.
 */
class HttpSendOpaTest {
    private val opa = File(System.getenv("OPA_BIN") ?: "../../../.bench-tools/opa")

    @TestFactory
    fun `OPA gives the results of the cases`(): List<DynamicTest> {
        assumeTrue(opa.canExecute(), "no opa binary")
        return HttpSendCase.all.map { case -> DynamicTest.dynamicTest(case.note) { assertEquals(case.wanted, outcome(case)) } }
    }

    @Test
    fun `the builtin has the description of OPA`() {
        assumeTrue(opa.canExecute(), "no opa binary")
        val process = ProcessBuilder(opa.absolutePath, "capabilities", "--current").redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val capabilities = JsonReader.parse(process.inputStream.readAllBytes().toString(Charsets.UTF_8)) as Obj
        process.waitFor()
        val opaBuiltin = (capabilities["builtins"] as Arr).items.map { it as Obj }.single { it["name"] == Str("http.send") }
        assertEquals((opaBuiltin["description"] as Str).value, Builtins.httpSend(testApp())["http.send"]!!.description)
    }

    private fun outcome(case: HttpSendCase): HttpSendOutcome {
        val server = testApp().asServer(SunHttp(0)).start()
        val dir = Files.createTempDirectory("http-send").toFile()
        try {
            val host = "127.0.0.1:${server.port()}"
            val other = "localhost:${server.port()}"
            val args = mutableListOf(opa.absolutePath, "eval", "--strict-builtin-errors", "-f", "json")
            case.modules?.let { File(dir, "p.rego").writeText(case.fill(it, host, other)); args += listOf("-d", "p.rego") }
            args += case.fill(case.query, host, other)
            val process = ProcessBuilder(args).directory(dir).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            val output = JsonReader.parse(process.inputStream.readAllBytes().toString(Charsets.UTF_8)) as Obj
            process.waitFor()
            val error = (output["errors"] as Arr?)?.items?.single() as Obj?
            val outcome = if (error != null) HttpSendOutcome(null, "${(error["code"] as Str).value}: ${(error["message"] as Str).value}")
            else HttpSendOutcome((((output["result"] as Arr).items.single() as Obj)["bindings"] as Obj)["x"], null)
            return outcome.unfilled(host, other)
        } finally {
            server.stop()
            dir.deleteRecursively()
        }
    }
}
