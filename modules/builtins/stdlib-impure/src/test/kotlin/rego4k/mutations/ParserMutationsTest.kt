package rego4k.mutations

import rego4k.parser.grammar.Parser
import rego4k.parser.grammar.MetadataBlocks
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.errors.RegoException
import kotlin.random.Random

/**
 * The parser must give a module, a query or a [RegoException] for each source, and no other exception. The test
 * mutates the queries and the modules of OPA's conformance suite ([mutate]). A seeded random source picks [MUTATIONS]
 * mutations of each source, so the test is deterministic.
 *
 * Before the fix, a backslash at the end of a string or of a template string, for example `x = $"a\`, gave a
 * `StringIndexOutOfBoundsException`.
 */
class ParserMutationsTest {
    @Test
    fun `the parser gives a result or a RegoException for each mutated source`() {
        val suite = SuiteSources()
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
            suite.queries.forEach { examine(it, Parser()::parseQuery) }
            suite.modules.forEach { examine(it) { source -> Parser(metadataBlocks = MetadataBlocks.COMMENTS).parseModule(source, "m.rego") } }
        }, "mutations", 64L * 1024 * 1024)
        thread.start()
        thread.join()
        assertEquals(emptyList<String>(), crashes.take(20))
        assertTrue(parsed > 50_000, "parsed $parsed sources")
    }

    private companion object {
        /** The number of mutations of each source. */
        const val MUTATIONS = 20
    }
}
