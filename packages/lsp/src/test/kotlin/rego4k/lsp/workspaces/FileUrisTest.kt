package rego4k.lsp.workspaces

import org.eclipse.lsp4j.Location
import org.eclipse.lsp4j.Range
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import rego4k.lsp.sessions.LspSession
import rego4k.lsp.sessions.position
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

/** The workspace has each file one time, for each form of its URI. */
class FileUrisTest {
    @Test
    fun `the forms of the URI of one file give one URI`() {
        val uri = "file:///a/b.rego"
        listOf("file:/a/b.rego", "file:///a/%62.rego", "file:///a/c/../b.rego", "file:///a/./b.rego").forEach {
            assertEquals(uri, normalizedUri(it), it)
        }
        assertEquals(Path.of("/a/b c.rego").toUri().toString(), normalizedUri("file:/a/b%20c.rego"))
    }

    @Test
    fun `a URI that does not name a local file stays as it is`() {
        listOf("untitled:Untitled-1", "file://host/a/b.rego", "file:///a/b.rego?q", "not a uri").forEach { assertEquals(it, normalizedUri(it)) }
    }

    @Test
    fun `a document that the editor opens with a different URI from the file on the disk is one file`(@TempDir folder: Path) {
        val text = "package x\n\ndefault p := 1\n"
        val file = folder.resolve("a b").createDirectories().resolve("x.rego").apply { writeText(text) }
        val diskUri = file.toUri().toString()
        val editorUri = "file:" + folder.resolve("a%20b/../a%20b/%78.rego").toString()
        LspSession(folder).use { session ->
            // If the workspace has the file two times, the compiler finds two default rules for `p`.
            session.open(editorUri, text, published = diskUri)
            assertEquals(mapOf(diskUri to emptyList<Any>()), session.diagnostics(diskUri))
            val p = Range(position(text, "p :="), position(text, "p :=", offset = 1))
            assertEquals(listOf(Location(diskUri, p)), session.definitions(editorUri, p.start))
            assertEquals(listOf("package x"), session.outline(editorUri).map { it.name })
        }
    }
}
