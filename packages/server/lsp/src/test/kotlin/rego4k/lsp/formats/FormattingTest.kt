package rego4k.lsp.formats

import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.TextEdit
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import rego4k.lsp.sessions.LspSession

/** The formatting of a document (`textDocument/formatting`). The expected text is the output of `opa fmt`. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FormattingTest {
    private val session = LspSession()

    @AfterAll
    fun close() = session.close()

    @Test
    fun `a document gets one edit that replaces its whole text with the text of opa fmt`() {
        val uri = "file:///ws/unformatted.rego"
        session.open(uri, "package app\nallow if { input.admin\n  input.user == \"alice\" }")
        val expected = "package app\n\nallow if {\n\tinput.admin\n\tinput.user == \"alice\"\n}\n"
        assertEquals(listOf(TextEdit(Range(Position(0, 0), Position(2, 25)), expected)), session.formatting(uri))
    }

    @Test
    fun `a formatted document gets no edit`() {
        val uri = "file:///ws/formatted.rego"
        session.open(uri, "package app\n\nallow if input.admin\n")
        assertEquals(emptyList<TextEdit>(), session.formatting(uri))
    }

    @Test
    fun `a document that does not parse gets no edit`() {
        val uri = "file:///ws/broken.rego"
        session.open(uri, "package app\nallow if {\n")
        assertEquals(emptyList<TextEdit>(), session.formatting(uri))
        assertEquals(emptyList<String>(), session.logs())
    }
}
