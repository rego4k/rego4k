package rego4k.lsp

import org.eclipse.lsp4j.Location
import org.eclipse.lsp4j.Range
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.lsp.diagnostics.diagnostics
import rego4k.lsp.hovers.hover
import rego4k.lsp.indexes.Index
import rego4k.lsp.outlines.outline
import rego4k.lsp.sessions.position
import rego4k.lsp.workspaces.Workspace
import rego4k.stdlib.stdlib
import rego4k.re2.Re2Engine

/**
 * A module with chains of [N] operators. The parser makes a tree of calls that is [N] - 1 levels deep for each chain.
 * The parser and the compiler do not use the stack in proportion to the depth of a term, so the server must not do that either.
 *
 * The test runs the steps of the requests of the server on a thread with a stack of 512 KB, for [N] and for [N] / 10.
 * It fails if [N] takes much more than 10 times as long as [N] / 10 (see [onSmallStackInLinearTime]). Before the fix,
 * the walk over the names of a rule gave a `StackOverflowError`.
 */
class LongInputsTest {
    @Test
    fun `each request works on deep terms on a small stack and in linear time`() = onSmallStackInLinearTime { n -> requests(n) }

    /** The steps of the requests on the module of size [n]. */
    private fun requests(n: Int) {
        val module = module(n)
        val rego = Rego(Builtins.Pure.stdlib(Re2Engine))
        val workspace = Workspace(rego)
        workspace.edit(URI, module)
        val files = workspace.files()
        assertEquals(mapOf(URI to emptyList<Any>()), diagnostics(files, rego))
        val index = Index(files, Builtins.Pure.stdlib(Re2Engine))

        val a = index.at(URI, position(module, "a + a"))!!
        assertEquals(listOf(varAt(module, "a := 1")), index.definitions(a.target))
        assertEquals(n + 1, index.references(a.target, includeDeclarations = true).size)
        val b = index.at(URI, position(module, "b]"))!!
        assertEquals(3 * n / 4 + 1, index.references(b.target, includeDeclarations = true).size)
        val deepest = index.at(URI, position(module, "[z", offset = 1))!!
        assertEquals(listOf(varAt(module, "z := 1")), index.definitions(deepest.target))
        assertEquals("rule `data.p.ones`", hover(index.at(URI, position(module, "ones"))!!, index, Builtins.Pure.stdlib(Re2Engine))!!.contents.right.value.lines().first())
        assertEquals(listOf("ones", "sum", "collections", "nested"), outline(index.definitionsIn(URI)).single().children.map { it.name })
    }

    /** The location of the one-character var at the start of [snippet] in [module]. */
    private fun varAt(module: String, snippet: String) = Location(URI, Range(position(module, snippet), position(module, snippet, offset = 1)))

    private companion object {
        const val URI = "file:///ws/p.rego"
        const val N = 20_000

        /**
         * The number of levels of nested collections, with 3 brackets in each level. Before the fix, the steps of the
         * compiler that were a recursion over nested collections overflowed the stack at 300 levels.
         */
        const val NESTED = 10_000

        /** Each kind of collection, in a chain of n operators. */
        fun collections(n: Int) = (0 until n / 4).joinToString(" + ") { "count([b]) + count({b}) + count({\"k\": b}) + count([y | y := 1])" }

        fun module(n: Int) = """
            |package p
            |
            |ones := ${(0 until n).joinToString(" + ") { "1" }}
            |
            |sum := s if {
            |    a := 1
            |    s := ${(0 until n).joinToString(" + ") { "a" }}
            |}
            |
            |collections := c if {
            |    b := 1
            |    c := ${collections(n)}
            |}
            |
            |nested := ${"[{\"k\": {".repeat(NESTED)}[z | z := 1]${"}}]".repeat(NESTED)}
            |""".trimMargin()

        /**
         * The maximum ratio of the time of [N] to the time of [N] / 10. If each step is linear, the ratio is about 10.
         * If a step is quadratic, it is about 100. A slow machine makes both times longer, so the ratio stays.
         */
        const val MAX_RATIO = 30

        /** The number of timed runs of each size. Other work on the machine only adds time, so the shortest run is the best estimate. */
        const val RUNS = 3

        /** A run of [N] that takes less time than this does not fail. Its time is mostly noise, and it has no slow step to find. */
        const val MIN_MS = 1_000L

        /**
         * Runs [f] for [N] / 10 one time to warm the JIT compiler, without a timer. Then it times [RUNS] runs of [N] / 10
         * and [RUNS] runs of [N], each on a thread with a stack of 512 KB, and keeps the shortest time of each size. Other
         * work on the machine only adds time. Fails if [f] throws, or if [N] takes more than [MAX_RATIO] times as long as
         * [N] / 10, and more than [MIN_MS].
         */
        fun onSmallStackInLinearTime(f: (n: Int) -> Unit) {
            fun ms(n: Int): Long {
                var result: Result<Unit>? = null
                val start = System.nanoTime()
                val thread = Thread(null, { result = runCatching { f(n) } }, "long inputs", 512L * 1024)
                thread.start()
                thread.join()
                result!!.getOrThrow()
                return (System.nanoTime() - start) / 1_000_000
            }
            ms(N / 10)
            val small = (1..RUNS).minOf { ms(N / 10) }
            val large = (1..RUNS).minOf { ms(N) }
            assertTrue(large < MIN_MS || large < MAX_RATIO * small) {
                "The requests took $large ms for $N, and $small ms for ${N / 10}. The maximum ratio is $MAX_RATIO. Each time is the shortest of $RUNS runs."
            }
        }
    }
}
