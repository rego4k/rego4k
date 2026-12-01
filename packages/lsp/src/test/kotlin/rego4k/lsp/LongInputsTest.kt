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

/**
 * A module with chains of [N] operators. The parser makes a tree of calls that is [N] - 1 levels deep for each chain.
 * The parser and the compiler do not use the stack in proportion to the depth of a term, so the server must not do that either.
 *
 * The test runs the steps of the requests of the server on a thread with a stack of 512 KB, and fails if they do not end
 * in [LIMIT_MS]. Before the fix, the walk over the names of a rule gave a `StackOverflowError`.
 */
class LongInputsTest {
    @Test
    fun `each request works on deep terms on a small stack and in linear time`() = onSmallStackInTime {
        val rego = Rego(Builtins.stdlib)
        val workspace = Workspace(rego)
        workspace.edit(URI, module)
        val files = workspace.files()
        assertEquals(mapOf(URI to emptyList<Any>()), diagnostics(files, rego))
        val index = Index(files, Builtins.stdlib)

        val a = index.at(URI, position(module, "a + a"))!!
        assertEquals(listOf(varAt("a := 1")), index.definitions(a.target))
        assertEquals(N + 1, index.references(a.target, includeDeclarations = true).size)
        val b = index.at(URI, position(module, "b]"))!!
        assertEquals(3 * N / 4 + 1, index.references(b.target, includeDeclarations = true).size)
        val deepest = index.at(URI, position(module, "[z", offset = 1))!!
        assertEquals(listOf(varAt("z := 1")), index.definitions(deepest.target))
        assertEquals("rule `data.p.ones`", hover(index.at(URI, position(module, "ones"))!!, index, Builtins.stdlib)!!.contents.right.value.lines().first())
        assertEquals(listOf("ones", "sum", "collections", "nested"), outline(index.definitionsIn(URI)).single().children.map { it.name })
    }

    /** The location of the one-character var at the start of [snippet]. */
    private fun varAt(snippet: String) = Location(URI, Range(position(module, snippet), position(module, snippet, offset = 1)))

    private companion object {
        const val URI = "file:///ws/p.rego"
        const val N = 20_000

        /**
         * The number of levels of nested collections, with 3 brackets in each level. The parser reads 10000 levels of
         * brackets on a small stack, but some steps of the compiler are a recursion over nested collections. They overflow
         * the stack at 300 levels.
         */
        const val NESTED = 100

        /** The time in which the requests must end. They take less than 2 s if each step is linear in the size of the input. */
        const val LIMIT_MS = 5_000L

        /** Each kind of collection, in a chain of [N] operators. */
        val collections = (0 until N / 4).joinToString(" + ") { "count([b]) + count({b}) + count({\"k\": b}) + count([y | y := 1])" }

        val module = """
            |package p
            |
            |ones := ${(0 until N).joinToString(" + ") { "1" }}
            |
            |sum := s if {
            |    a := 1
            |    s := ${(0 until N).joinToString(" + ") { "a" }}
            |}
            |
            |collections := c if {
            |    b := 1
            |    c := $collections
            |}
            |
            |nested := ${"[{\"k\": {".repeat(NESTED)}[z | z := 1]${"}}]".repeat(NESTED)}
            |""".trimMargin()

        /** Runs [f] on a thread with a stack of 512 KB, and fails if [f] throws or does not end in [LIMIT_MS]. */
        fun onSmallStackInTime(f: () -> Unit) {
            var result: Result<Unit>? = null
            val start = System.nanoTime()
            val thread = Thread(null, { result = runCatching(f) }, "long inputs", 512L * 1024)
            thread.start()
            thread.join()
            result!!.getOrThrow()
            val ms = (System.nanoTime() - start) / 1_000_000
            assertTrue(ms < LIMIT_MS) { "The requests took $ms ms. The limit is $LIMIT_MS ms." }
        }
    }
}
