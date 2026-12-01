package rego4k.lsp

import org.eclipse.lsp4j.Location
import org.eclipse.lsp4j.Range
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import rego4k.lsp.sessions.LspSession
import rego4k.lsp.sessions.Workspaces
import rego4k.lsp.sessions.Workspaces.APP
import rego4k.lsp.sessions.Workspaces.LIB
import rego4k.lsp.sessions.Workspaces.app
import rego4k.lsp.sessions.Workspaces.lib
import rego4k.lsp.sessions.position
import rego4k.lsp.sessions.range

/** Go-to-definition and references in [Workspaces]. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class NavigationTest {
    private val session = Workspaces.session()

    @AfterAll
    fun close() = session.close()

    private fun inApp(snippet: String, occurrence: Int = 0) = Location(APP, range(app, snippet, occurrence))
    private fun inLib(snippet: String, occurrence: Int = 0) = Location(LIB, range(lib, snippet, occurrence))

    /** The location of the one-character var at [offset] in the [occurrence]-th [snippet] of the app. */
    private fun appVar(snippet: String, offset: Int, occurrence: Int = 0) =
        Location(APP, Range(position(app, snippet, occurrence, offset), position(app, snippet, occurrence, offset + 1)))

    @Test
    fun `a rule goes to each of its definitions, the default rule too`() {
        assertEquals(setOf(inApp("allow", 0), inApp("allow", 1), inApp("allow", 2)), session.definitions(APP, position(app, "not allow", offset = 4)).toSet())
    }

    @Test
    fun `a multi-value rule in another package goes to its definition`() {
        assertEquals(listOf(inLib("admins", 1)), session.definitions(APP, position(app, "admins")))
    }

    @Test
    fun `an import alias goes to its package`() {
        assertEquals(listOf(inLib("lib")), session.definitions(APP, position(app, "library.admins")))
        assertEquals(listOf(inLib("lib")), session.definitions(APP, position(app, "library")))
    }

    @Test
    fun `a ref through an import goes to the rule of its path`() {
        assertEquals(listOf(inLib("writer")), session.definitions(APP, position(app, "writer")))
    }

    @Test
    fun `a path above rules goes to the rules below it`() {
        assertEquals(setOf(inLib("reader"), inLib("writer")), session.definitions(APP, position(app, "r.writer")).toSet())
    }

    @Test
    fun `a function call through data goes to the function, and its else branches go to it too`() {
        assertEquals(listOf(inLib("grade")), session.definitions(APP, position(app, "grade")))
        assertEquals(listOf(inLib("grade")), session.definitions(LIB, position(lib, "else", 1)))
    }

    @Test
    fun `a local var goes to its declaration in its own scope`() {
        assertEquals(listOf(appVar("some n", 5)), session.definitions(APP, position(app, "startswith(n", offset = 11)))
        assertEquals(listOf(appVar("[n | n :=", 5)), session.definitions(APP, position(app, "[n | n :=", offset = 1)))
        assertEquals(listOf(inLib("user", 0)), session.definitions(LIB, position(lib, "user.admin")))
        assertEquals(listOf(Location(LIB, range(lib, "x"))), session.definitions(LIB, position(lib, "x * 2")))
    }

    @Test
    fun `a local var that has the name of a rule hides the rule`() {
        assertEquals(listOf(inApp("allow", 4)), session.definitions(APP, position(app, "allow == 1")))
    }

    @Test
    fun `a builtin has no definition`() {
        assertEquals(emptyList<Location>(), session.definitions(APP, position(app, "count")))
    }

    @Test
    fun `the references of a local var are in its scope only`() {
        assertEquals(
            listOf(appVar("[n | some", 1), appVar("some n", 5), appVar("startswith(n", 11)),
            session.references(APP, position(app, "some n", offset = 5)),
        )
    }

    @Test
    fun `the references of a function are in each module, with or without its declaration`() {
        assertEquals(setOf(inLib("double"), inApp("double")), session.references(LIB, position(lib, "double")).toSet())
        assertEquals(listOf(inApp("double")), session.references(LIB, position(lib, "double"), includeDeclaration = false))
    }

    @Test
    fun `the references of a rule include its uses and its definitions`() {
        assertEquals(
            setOf(inApp("allow", 0), inApp("allow", 1), inApp("allow", 2), inApp("allow", 3)),
            session.references(APP, position(app, "not allow", offset = 4)).toSet(),
        )
    }

    @Test
    fun `the head var of a rule with more bodies has one occurrence and goes to its declaration in each body`() = LspSession().use { session ->
        val uri = "file:///ws/more.rego"
        val text = "package more\n\nq contains x if {\n    x := 1\n    y := x\n} {\n    x := 2\n    y := x\n} {\n    some x in [3]\n}\n"
        session.open(uri, text)
        fun at(snippet: String, occurrence: Int = 0) = Location(uri, Range(position(text, snippet, occurrence), position(text, snippet, occurrence, 1)))
        val head = position(text, "x if")
        assertEquals(listOf(at("x := 1"), at("x := 2"), at("x in")), session.definitions(uri, head))
        assertEquals(
            listOf(at("x if"), at("x := 1"), at("x\n", 0), at("x := 2"), at("x\n", 1), at("x in")),
            session.references(uri, head).sortedWith(compareBy({ it.range.start.line }, { it.range.start.character })),
        )
        // A var of one body that is not in the head is a different var in each body.
        assertEquals(listOf(at("y :=", 0)), session.references(uri, position(text, "y :=", 0)))
    }

    @Test
    fun `a position without a name has no definition`() {
        assertEquals(emptyList<Location>(), session.definitions(APP, position(app, "\"a\"")))
        assertEquals(emptyList<String>(), session.logs())
    }
}
