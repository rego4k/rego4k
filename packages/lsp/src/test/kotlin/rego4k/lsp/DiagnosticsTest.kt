package rego4k.lsp

import org.eclipse.lsp4j.Position
import rego4k.lsp.sessions.LspSession
import org.eclipse.lsp4j.Range
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.time.Duration.Companion.seconds

class DiagnosticsTest {
    private val lib = "file:///ws/lib.rego"
    private val app = "file:///ws/app.rego"

    @Test
    fun `a parse error has OPA's message and the range of the token`() = LspSession().use { session ->
        session.open(app, "package app\n\nallow if {\n    input.x ==\n}\n")
        val error = session.diagnostics(app).getValue(app).single()
        assertEquals("unexpected } token", error.message.left)
        assertEquals("rego_parse_error", error.code.left)
        assertEquals(Range(Position(4, 0), Position(4, 1)), error.range)
    }

    @Test
    fun `a compile error has OPA's message, its details and the range of the term`() = LspSession().use { session ->
        session.open(app, "package app\n\nn := count(1)\n")
        val error = session.diagnostics(app).getValue(app).single()
        assertEquals("rego_type_error", error.code.left)
        assertEquals("count: invalid argument(s)\n\thave: (number, ???)\n\twant: (collection: any<...>, n: number)", error.message.left)
        assertEquals(Range(Position(2, 5), Position(2, 13)), error.range)
    }

    @Test
    fun `a change in one module gives and removes an error in another module`() = LspSession().use { session ->
        session.open(lib, "package lib\n\ndouble(x) := x * 2\n")
        session.open(app, "package app\n\nimport data.lib\n\nn := lib.double(1, 2)\n")
        val error = session.diagnostics(lib, app).getValue(app).single()
        assertEquals("rego_type_error", error.code.left)
        assertEquals(Range(Position(4, 5), Position(4, 21)), error.range)

        session.change(lib, "package lib\n\ndouble(x, y) := x * y\n")
        assertEquals(mapOf(lib to emptyList<Any>(), app to emptyList()), session.diagnostics(lib, app))
    }

    @Test
    fun `while a module does not parse, the other modules get no compile errors`() = LspSession().use { session ->
        session.open(lib, "package lib\n\ndouble(x) := x * 2\n")
        session.open(app, "package app\n\nn := data.lib.double(1)\n")
        session.change(lib, "package lib\n\ndouble(x) := \n")
        val diagnostics = session.diagnostics(lib, app)
        assertEquals(setOf("rego_parse_error"), diagnostics.getValue(lib).map { it.code.left }.toSet())
        assertEquals(emptyList<Any>(), diagnostics.getValue(app))
    }

    @Test
    fun `the server compiles the workspace one time after a sequence of changes`() = LspSession(debounce = 1.seconds).use { session ->
        session.open(app, "package app\n\nn := 1\n")
        (2..10).forEach { session.change(app, "package app\n\nn := count($it)\n", await = false) }
        assertEquals(1, session.diagnostics(app).getValue(app).size)
        // One publication after the open, and one after all the changes.
        assertEquals(2, session.publications(app))
    }

    @Test
    fun `the server compiles the files of the workspace folder with the open documents`(@TempDir folder: Path) {
        folder.resolve("lib.rego").writeText("package lib\n\ndouble(x) := x * 2\n")
        val libUri = folder.resolve("lib.rego").toUri().toString()
        val appUri = folder.resolve("app.rego").toUri().toString()
        LspSession(folder).use { session ->
            session.open(appUri, "package app\n\nn := data.lib.double(1, 2, 3)\n")
            val diagnostics = session.diagnostics(libUri, appUri)
            assertEquals(emptyList<Any>(), diagnostics.getValue(libUri))
            assertEquals(listOf("rego_type_error"), diagnostics.getValue(appUri).map { it.code.left })
        }
    }

    @Test
    fun `a closed document that is not on the disk leaves the workspace and loses its diagnostics`() = LspSession().use { session ->
        session.open(app, "package app\n\nn := count(1)\n")
        assertEquals(1, session.diagnostics(app).getValue(app).size)
        session.closeDocument(app)
        assertEquals(emptyList<Any>(), session.diagnostics(app).getValue(app))
        assertEquals(emptyList<String>(), session.logs())
    }
}
