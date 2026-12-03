package rego4k.formatter

import rego4k.parser.grammar.Parser
import rego4k.parser.grammar.MetadataBlocks
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import rego4k.errors.RegoException
import java.io.File
import java.nio.file.Files
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Compares the formatter with `opa fmt` of OPA. The modules are the modules of OPA's conformance suite (`fetchOpaTests`
 * downloads it), and one layout mutation of each module ([mutateLayout]). The test needs the opa binary in `OPA_BIN` or
 * in `.bench-tools/opa`. Without it, the test does not run.
 *
 * For each module, the result of rego4k must be the result of OPA, byte for byte. A second format of the result must
 * also give the result of OPA. OPA's formatter does not always give the same text two times: for example, a second
 * format moves a comment after `:=` to the end of the line. If only one of the two gives an error, the reason must be
 * one of these:
 * - The parser of rego4k does not read the text that OPA's formatter gave. This is a difference of the parsers, not of
 *   the formatters.
 * - OPA's formatter gave a text that OPA's parser does not read (`the result is invalid`), and rego4k gave a text that parses.
 */
class OpaFormatTest {
    private val opa = File(System.getenv("OPA_BIN") ?: "../../.bench-tools/opa")

    @Test
    fun `the formatter gives the text of opa fmt`() {
        assumeTrue(opa.canExecute(), "no opa binary")
        val modules = suiteModules()
        check(modules.size > 1000) { "the conformance suite is not in ${System.getProperty("opa.tests.dir")}" }
        val random = Random(1)
        val sources = modules + modules.map { mutateLayout(it, random) }
        val expected = opaFormat(sources)
        val failures = mutableListOf<String>()
        var equal = 0
        val formattedAgain = mutableListOf<Pair<String, Result<String>>>()
        sources.zip(expected).forEachIndexed { i, (source, opaResult) ->
            val result = runCatching { Formatter.format(source) }
            val text = result.getOrNull()
            when {
                text != null && text == opaResult.output -> {
                    equal++
                    val again = runCatching { Formatter.format(text) }
                    if (again.getOrNull() != text) formattedAgain += text to again
                }
                text != null && opaResult.output == null && "the result is invalid" in opaResult.error -> {}
                text == null && opaResult.output != null && !parses(opaResult.output) -> {}
                text == null && opaResult.output == null -> {}
                else -> failures += "module $i:\n$source\n--- opa:\n${opaResult.output ?: opaResult.error}\n--- rego4k:\n${text ?: result.exceptionOrNull()}"
            }
        }
        formattedAgain.zip(opaFormat(formattedAgain.map { it.first })) { (text, again), opaResult ->
            if (again.getOrNull() != opaResult.output) failures += "a second format:\n$text\n--- opa:\n${opaResult.output ?: opaResult.error}\n--- rego4k:\n${again.getOrNull() ?: again.exceptionOrNull()}"
        }
        println("opa fmt: $equal of ${sources.size} modules are equal, ${formattedAgain.size} change in a second format")
        assertEquals(emptyList<String>(), failures.take(5), "${failures.size} differences")
    }

    @Suppress("UNCHECKED_CAST") // The YAML of a test file is a map with a list of cases. Each case is a map.
    private fun suiteModules(): List<String> =
        File(System.getProperty("opa.tests.dir")).walkTopDown().filter { it.isFile && it.extension == "yaml" }.sorted().flatMap { file ->
            val cases = (Load(LoadSettings.builder().build()).loadFromString(file.readText()) as Map<String, Any?>)["cases"] as List<Map<String, Any?>>
            cases.flatMap { (it["modules"] as List<String>?).orEmpty() }
        }.distinct().toList()

    private fun parses(text: String) = try {
        Parser(metadataBlocks = MetadataBlocks.COMMENTS).parseModule(text, "policy.rego")
        true
    } catch (_: RegoException) {
        false
    }

    /** The output of `opa fmt`, or its error. */
    private class OpaResult(val output: String?, val error: String)

    /** Formats each of [sources] with `opa fmt`, in 4 processes at a time. */
    private fun opaFormat(sources: List<String>): List<OpaResult> {
        val dir = Files.createTempDirectory("opa-fmt").toFile()
        val pool = Executors.newFixedThreadPool(4)
        try {
            val futures = sources.mapIndexed { i, source ->
                val file = File(dir, "m$i.rego").also { it.writeText(source) }
                pool.submit(Callable {
                    val process = ProcessBuilder(opa.absolutePath, "fmt", file.absolutePath).start()
                    val output = process.inputStream.bufferedReader().readText()
                    val error = process.errorStream.bufferedReader().readText()
                    check(process.waitFor(30, TimeUnit.SECONDS)) { "opa fmt did not stop" }
                    if (process.exitValue() == 0) OpaResult(output, "") else OpaResult(null, output + error)
                })
            }
            return futures.map { it.get() }
        } finally {
            pool.shutdown()
            dir.deleteRecursively()
        }
    }
}
