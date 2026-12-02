package rego4k.mutations

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.errors.RegoException
import rego4k.parser.grammar.RegoParser
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.yaml.yaml
import java.io.File
import kotlin.random.Random

/**
 * The parser must give a module, a query or a [RegoException] for each source, and no other exception. The test
 * mutates the queries and the modules of OPA's conformance suite: it deletes, inserts or replaces one character, or it
 * cuts the source at a position. A seeded random source picks [MUTATIONS] mutations of each source, so the test is
 * deterministic.
 *
 * Before the fix, a backslash at the end of a string or of a template string, for example `x = $"a\`, gave a
 * `StringIndexOutOfBoundsException`.
 */
class ParserMutationsTest {
    private val yaml = Rego(Builtins.yaml).compileModules(emptyList())

    @Test
    fun `the parser gives a result or a RegoException for each mutated source`() {
        val cases = File(System.getProperty("opa.tests.dir")).walkTopDown().filter { it.name.endsWith(".yaml") }.sortedBy { it.path }
            .flatMap { file -> ((yaml.eval("yaml.unmarshal(input)", Str(file.readText())) as Obj)["cases"] as Arr).items }
            .map { it as Obj }.toList()
        val queries = cases.mapNotNull { (it["query"] as? Str)?.value }.distinct()
        val modules = cases.flatMap { (it["modules"] as? Arr)?.items.orEmpty() }.map { (it as Str).value }.distinct()
        val random = Random(1)
        val crashes = mutableListOf<String>()
        var parsed = 0
        fun examine(source: String, parse: (String) -> Any) {
            repeat(MUTATIONS) {
                val mutated = mutate(source, random)
                parsed++
                try {
                    parse(mutated)
                } catch (_: RegoException) {
                } catch (e: Exception) {
                    crashes += "$mutated: $e"
                }
            }
        }
        val thread = Thread(null, {
            queries.forEach { examine(it, RegoParser::parseQuery) }
            modules.forEach { examine(it) { source -> RegoParser.parseModuleWithoutAnnotations(source, "m.rego") } }
        }, "mutations", 64L * 1024 * 1024)
        thread.start()
        thread.join()
        assertEquals(emptyList<String>(), crashes.take(20))
        assertTrue(parsed > 50_000, "parsed $parsed sources")
    }

    /** [source] with one random mutation: a deletion, an insertion or a replacement of a character, or a cut. */
    private fun mutate(source: String, random: Random): String {
        val at = random.nextInt(source.length + 1)
        val c = CHARACTERS[random.nextInt(CHARACTERS.length)]
        return when (random.nextInt(4)) {
            0 -> if (at < source.length) source.removeRange(at, at + 1) else source
            1 -> source.substring(0, at) + c + source.substring(at)
            2 -> if (at < source.length) source.substring(0, at) + c + source.substring(at + 1) else source + c
            else -> source.substring(0, at)
        }
    }

    private companion object {
        /** The number of mutations of each source. */
        const val MUTATIONS = 20

        /** The characters that a mutation inserts: the characters of the tokens of Rego, and some others. */
        const val CHARACTERS = "{}[]()\$`\"\\|:=,.;\n\t x1_#-+*/%&<>!@é"
    }
}
