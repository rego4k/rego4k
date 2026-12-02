package rego4k.lsp.completions

import org.eclipse.lsp4j.Position
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.lsp.sessions.LspSession
import rego4k.lsp.sessions.Workspaces
import rego4k.lsp.sessions.Workspaces.APP
import rego4k.lsp.sessions.Workspaces.app
import rego4k.lsp.sessions.position
import rego4k.lsp.sessions.positionAt

/** Completions in [Workspaces]. Each item has the form `label: kind detail`. */
class CompletionsTest {
    private fun LspSession.items(position: Position): List<String> = completion(APP, position).map { "${it.label}: ${it.kind} ${it.detail}" }

    /** The items at the end of the app with the line [line] at its end. The app does not parse with most of these lines. */
    private fun itemsAfter(line: String): List<String> = Workspaces.session().use { session ->
        val text = "$app$line"
        session.change(APP, text)
        session.items(positionAt(text, text.length))
    }

    @Test
    fun `after data and a dot, the packages`() {
        assertEquals(listOf("app: Module package data.app", "lib: Module package data.lib"), itemsAfter("x := data.").sorted())
    }

    @Test
    fun `after the path of a package, its rules, its functions and the paths above rules`() {
        assertEquals(
            listOf(
                "admins: Field multi-value rule data.lib.admins",
                "double: Function function data.lib.double",
                "grade: Function function data.lib.grade",
                "roles: Module data.lib.roles",
            ),
            itemsAfter("x := data.lib.").sorted(),
        )
    }

    @Test
    fun `after an import alias, the rules of its path`() {
        assertEquals(listOf("reader: Field rule data.lib.roles.reader", "writer: Field rule data.lib.roles.writer"), itemsAfter("x := r.").sorted())
        assertEquals(itemsAfter("x := data.lib.").sorted(), itemsAfter("x := library.").sorted())
    }

    @Test
    fun `in an import, the packages`() {
        assertEquals(listOf("app: Module package data.app", "lib: Module package data.lib"), itemsAfter("import data.").sorted())
    }

    @Test
    fun `after the name of a builtin namespace, its builtins with their signatures`() {
        assertTrue("now_ns: Function now := time.now_ns()" in itemsAfter("x := time."))
    }

    @Test
    fun `a builtin has the description of OPA as its documentation`() = Workspaces.session().use { session ->
        val item = session.completion(APP, position(app, "startswith")).single { it.label == "startswith" }
        assertEquals("Returns true if the search string begins with the base string.", item.documentation.left)
    }

    @Test
    fun `after a number, a call or input, nothing`() {
        listOf("x := 1.", "x := count([]).", "x := input.").forEach { assertEquals(emptyList<String>(), itemsAfter(it), it) }
    }

    @Test
    fun `a name gets the keywords, data and input, the rules of the package, the imports and the builtins`() = Workspaces.session().use { session ->
        val items = session.items(position(app, "deny"))
        val expected = listOf(
            "every: Keyword null", "null: Keyword null", "data: Module the data document", "input: Module the input document",
            "allow: Field rule data.app.allow", "level: Field rule data.app.level", "library: Module import data.lib", "r: Module import data.lib.roles",
            "startswith: Function result := startswith(search, base)",
        )
        assertTrue(items.containsAll(expected)) { "missing: ${expected - items.toSet()}" }
        assertTrue(items.none { it.startsWith("internal.") })
    }

    @Test
    fun `the rules of the package come from each module of the package`() = Workspaces.session().use { session ->
        session.open("file:///ws/app2.rego", "package app\n\nextra(x) := x\n")
        assertTrue("extra: Function function data.app.extra" in session.items(position(app, "deny")))
    }

    @Test
    fun `a name gets the local vars of the scopes at the position`() = Workspaces.session().use { session ->
        val n = "n: Variable local var"
        assertTrue(n in session.items(position(app, "startswith(n")))
        assertTrue(n in session.items(position(app, "[n | n :=", offset = 5)))
        assertTrue(n !in session.items(position(app, "other")))
        assertTrue(n !in session.items(position(app, "count")))
    }

    @Test
    fun `while the document does not parse, the local vars come from its last parse`() = Workspaces.session().use { session ->
        session.change(APP, app.replace("allow == 1", "allow == 1\n    x := "))
        assertTrue("allow: Variable local var" in session.items(position(app, "allow == 1")))
        // A local var hides the import alias `r`, and the server does not know the value of a local var.
        session.change(APP, app.replace("allow == 1", "r := 1\n    r == 1"))
        val text = app.replace("allow == 1", "r := 1\n    r.")
        session.change(APP, text)
        assertEquals(emptyList<String>(), session.items(position(text, "r.\n", offset = 2)))
        assertEquals(emptyList<String>(), session.logs())
    }
}
