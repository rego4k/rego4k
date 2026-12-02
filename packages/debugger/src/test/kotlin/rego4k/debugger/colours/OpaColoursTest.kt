package rego4k.debugger.colours

import org.graalvm.polyglot.Context
import org.graalvm.polyglot.Source
import org.graalvm.polyglot.Value
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.snakeyaml.engine.v2.api.Load
import org.snakeyaml.engine.v2.api.LoadSettings
import rego4k.parser.grammar.RegoTokens
import java.io.File

/**
 * The tokenizers of the browser (`components/colours.js`) give the same tokens as the scanners of the server:
 * `RegoTokens` for Rego and [jsonTokens] for JSON. The test runs the file that the page loads in GraalJS, in this JVM.
 * The texts are the modules and the queries of OPA's conformance suite (`fetchOpaTests` downloads it), and the tricky
 * texts of [ColoursTest]. Each text goes through both tokenizers, also a module through the JSON tokenizer, because
 * each tokenizer reads any text.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class OpaColoursTest {
    private val context = Context.newBuilder("js").option("engine.WarnInterpreterOnly", "false").option("js.esm-eval-returns-exports", "true").build()
    private val script: Value = context.eval(
        Source.newBuilder("js", File("src/main/kotlin/rego4k/debugger/components/colours.js")).mimeType("application/javascript+module").build(),
    )

    @AfterAll
    fun close() = context.close()

    @Test
    fun `the tokens of the browser are the tokens of the server, on the conformance suite`() {
        val root = File(System.getProperty("opa.tests.dir"))
        val files = root.walkTopDown().filter { it.isFile && it.extension == "yaml" }.sorted().toList()
        check(files.size > 100) { "the conformance suite is not in $root" }
        val texts = files.flatMap(::texts).distinct()
        check(texts.size > 1000) { "only ${texts.size} texts" }
        texts.forEach(::compare)
    }

    @Test
    fun `the tokens of the browser are the tokens of the server, on the tricky texts`() {
        listOf(
            "x := \$\"a {y} b {\$\"c {z} d\"} e\"",
            "x := \$`raw {[1, `n`]} \\{ text`",
            "s := \"a # not a comment\" # a comment",
            "n := 1.5e+10 + 2E-3 - .5",
            "s := \"no end\nnext := `also no end",
            "t := \$\"open {1 + ",
            "é ! \$ ~ x != y <= z >= w | a & b % c",
            "y := ١٢٣ + x٣",
            "{\"a\": [1, -2.5e10, true, null], \"b # c\": \"x\\\"y\"}",
            "{\"a\": tru, \"b",
            "{\"é\": nul, x: ñandú}",
            "",
        ).forEach(::compare)
    }

    /** The tokens of both tokenizers on the [text] are the tokens of the server. */
    private fun compare(text: String) {
        val rego = RegoTokens.of(text).map { Triple(it.kind.name.lowercase(), it.start, it.end) }
        assertEquals(rego, browser("regoTokens", text)) { "Rego: $text" }
        val json = jsonTokens(text).map { Triple(it.kind!!.name.lowercase(), it.start, it.end) }
        assertEquals(json, browser("jsonTokens", text)) { "JSON: $text" }
    }

    /** The tokens of the function [tokenizer] of `colours.js` on the [text]. */
    private fun browser(tokenizer: String, text: String): List<Triple<String, Int, Int>> {
        val tokens = script.getMember(tokenizer).execute(text)
        return (0 until tokens.arraySize).map { i ->
            val token = tokens.getArrayElement(i)
            Triple(token.getMember("kind").asString(), token.getMember("start").asInt(), token.getMember("end").asInt())
        }
    }
}

/** The modules and the queries of the cases of a test file of the conformance suite. */
@Suppress("UNCHECKED_CAST") // The YAML of a test file is a map with a list of cases. Each case is a map.
private fun texts(file: File): List<String> {
    val cases = (Load(LoadSettings.builder().build()).loadFromString(file.readText()) as Map<String, Any?>)["cases"] as List<Map<String, Any?>>
    return cases.flatMap { case -> (case["modules"] as List<String>?).orEmpty() + listOfNotNull(case["query"] as String?) }
}
