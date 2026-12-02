package rego4k.lsp.renames

import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.TextEdit
import org.eclipse.lsp4j.WorkspaceEdit
import org.eclipse.lsp4j.jsonrpc.ResponseErrorException
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.assertThrows
import rego4k.lsp.sessions.LspSession
import rego4k.lsp.sessions.Workspaces
import rego4k.lsp.sessions.Workspaces.APP
import rego4k.lsp.sessions.Workspaces.LIB
import rego4k.lsp.sessions.Workspaces.app
import rego4k.lsp.sessions.Workspaces.lib
import rego4k.lsp.sessions.position
import rego4k.lsp.sessions.range
import java.util.concurrent.ExecutionException

/** Renames in [Workspaces]. The tests apply the edits to the texts, and compare the new texts. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RenamesTest {
    private val session = Workspaces.session()

    @AfterAll
    fun close() = session.close()

    /** The texts of the files after [edit], by URI. A file without edits keeps its text. */
    private fun applied(edit: WorkspaceEdit, texts: Map<String, String> = mapOf(LIB to lib, APP to app)): Map<String, String> =
        texts.mapValues { (uri, text) -> apply(text, edit.changes[uri].orEmpty()) }

    private fun apply(text: String, edits: List<TextEdit>): String =
        edits.sortedWith(compareBy({ it.range.start.line }, { it.range.start.character })).reversed().fold(text) { result, edit ->
            result.substring(0, offset(result, edit.range.start)) + edit.newText + result.substring(offset(result, edit.range.end))
        }

    private fun offset(text: String, position: Position) = text.lineSequence().take(position.line).sumOf { it.length + 1 } + position.character

    /** The message of the error of the server for a rename at [position] in the app to [newName]. */
    private fun error(position: Position, newName: String): String {
        val e = assertThrows<ExecutionException> { session.rename(APP, position, newName) }
        return (e.cause as ResponseErrorException).responseError.message
    }

    @Test
    fun `a local var renames its occurrences in its scope`() {
        val renamed = applied(session.rename(APP, position(app, "some n", offset = 5), "name"))
        assertEquals(app.replace("[n | some n in input.names; startswith(n, ", "[name | some name in input.names; startswith(name, "), renamed[APP])
        assertEquals(lib, renamed[LIB])
    }

    @Test
    fun `a function renames its definition and its calls in each module`() {
        val renamed = applied(session.rename(LIB, position(lib, "double"), "twice"))
        assertEquals(lib.replace("double(x)", "twice(x)"), renamed[LIB])
        assertEquals(app.replace("library.double(1)", "library.twice(1)"), renamed[APP])
    }

    @Test
    fun `a rule with a ref head renames the last name of its head`() {
        val renamed = applied(session.rename(APP, position(app, "writer"), "editor"))
        assertEquals(lib.replace("roles.writer", "roles.editor"), renamed[LIB])
        assertEquals(app.replace("r.writer", "r.editor"), renamed[APP])
    }

    @Test
    fun `a path above rules renames each head and the path of an import, but not the alias`() {
        val renamed = applied(session.rename(LIB, position(lib, "roles"), "grants"))
        assertEquals(lib.replace("roles.", "grants."), renamed[LIB])
        assertEquals(app.replace("data.lib.roles as r", "data.lib.grants as r"), renamed[APP])
    }

    @Test
    fun `a rule with more definitions renames each of them, also in another module of the package`() = Workspaces.session().use { session ->
        val other = "file:///ws/other.rego"
        val otherText = "package app\n\nallow if input.admin\n\nlevel := data.app.allow\n"
        session.open(other, otherText)
        val renamed = applied(session.rename(APP, position(app, "not allow", offset = 4), "permit"), mapOf(APP to app, other to otherText))
        // The local var `allow` of the rule `shadow` hides the rule, so it stays.
        val expected = app.replace("default allow", "default permit").replace("allow if", "permit if").replace("not allow", "not permit")
        assertEquals(expected, renamed[APP])
        assertEquals(otherText.replace("allow", "permit"), renamed[other])
    }

    @Test
    fun `an import alias renames the alias and its uses in its module only`() {
        val renamed = applied(session.rename(APP, position(app, "library.admins"), "lib2"))
        assertEquals(app.replace("as library", "as lib2").replace("library.", "lib2."), renamed[APP])
        assertEquals(lib, renamed[LIB])
    }

    @Test
    fun `an import without an alias gets the new name as its alias`() = LspSession().use { session ->
        val uri = "file:///ws/plain.rego"
        val text = "package plain\n\nimport data.plain as p\nimport data.lib\n\nn := lib.double(1)\nm := data.lib.double(2)\n"
        session.open(LIB, lib)
        session.open(uri, text)
        val renamed = applied(session.rename(uri, position(text, "lib.double"), "library"), mapOf(uri to text))
        assertEquals(text.replace("import data.lib\n", "import data.lib as library\n").replace("n := lib.", "n := library."), renamed[uri])
    }

    @Test
    fun `the head var of a rule with more bodies renames the var in each body`() = LspSession().use { session ->
        val uri = "file:///ws/more.rego"
        val text = "package more\n\nq contains x if {\n    x := 1\n    y := x\n} {\n    x := 2\n    y := x\n}\n"
        session.open(uri, text)
        val renamed = applied(session.rename(uri, position(text, "x if"), "v"), mapOf(uri to text))
        assertEquals(text.replace("x", "v"), renamed[uri])
    }

    @Test
    fun `a string key of a rule stays a string`() = LspSession().use { session ->
        val uri = "file:///ws/keys.rego"
        val text = "package keys\n\nadmins := 1\n\nn := data.keys[\"admins\"]\n"
        session.open(uri, text)
        val renamed = applied(session.rename(uri, position(text, "admins"), "owners"), mapOf(uri to text))
        assertEquals(text.replace("admins", "owners"), renamed[uri])
    }

    @Test
    fun `the range of a rename is the range of the name`() {
        assertEquals(range(app, "library", 1), session.prepareRename(APP, position(app, "library.admins", offset = 3)))
        assertEquals(range(lib, "roles"), session.prepareRename(LIB, position(lib, "roles")))
    }

    @Test
    fun `a builtin, input, data, a keyword, a package and else cannot be renamed`() {
        listOf("count", "input.user", "data.lib", "if {", "lib as").forEach { assertNull(session.prepareRename(APP, position(app, it)), it) }
        assertNull(session.prepareRename(LIB, position(lib, "lib")))
        assertNull(session.prepareRename(LIB, position(lib, "else")))
        assertEquals("the server cannot rename the name at this position", error(position(app, "count"), "size"))
    }

    @Test
    fun `the new name must be a var name, and not a keyword`() {
        listOf("1x", "a-b", "in", "not", "true", "_", "data", "input", "").forEach { name ->
            assertEquals("\"$name\" is not a correct name: use a var name that is not a keyword, _, data or input", error(position(app, "deny"), name), name)
        }
    }

    @Test
    fun `a rule cannot be renamed while a file does not parse`() = Workspaces.session().use { session ->
        session.open("file:///ws/broken.rego", "package broken\n\nx := \n")
        val e = assertThrows<ExecutionException> { session.rename(APP, position(app, "deny"), "refuse") }
        assertEquals("the server cannot rename a rule while a file does not parse: file:///ws/broken.rego", (e.cause as ResponseErrorException).responseError.message)
    }
}
