package rego4k.lsp

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.lsp.sessions.Workspaces
import rego4k.lsp.sessions.Workspaces.APP
import rego4k.lsp.sessions.Workspaces.LIB
import rego4k.lsp.sessions.Workspaces.lib
import rego4k.lsp.sessions.range

/** The document symbols of the files of [Workspaces]. */
class OutlineTest {
    @Test
    fun `the outline is the package with its rules and functions in the order of the source`() = Workspaces.session().use { session ->
        val pkg = session.outline(LIB).single()
        assertEquals("package lib", pkg.name)
        assertEquals(range(lib, "lib"), pkg.selectionRange)
        assertEquals(
            listOf(
                "admins: multi-value rule", "double(x): function", "grade(score): function",
                "roles.reader: rule", "roles.writer: rule",
            ),
            pkg.children.map { "${it.name}: ${it.detail}" },
        )
        assertEquals(range(lib, "roles.writer := [\"read\", \"write\"]"), pkg.children.last().range)
        assertEquals(range(lib, "roles.writer"), pkg.children.last().selectionRange)
        assertEquals(
            listOf("allow: default rule", "allow: rule", "allow: rule", "deny: rule", "level: rule", "names: rule", "other: rule", "shadow: rule"),
            session.outline(APP).single().children.map { "${it.name}: ${it.detail}" },
        )
    }

    @Test
    fun `a file that does not parse has no outline`() = Workspaces.session().use { session ->
        session.change(APP, "package app\n\nallow if {\n")
        session.diagnostics(APP)
        assertEquals(emptyList<Any>(), session.outline(APP))
    }
}
