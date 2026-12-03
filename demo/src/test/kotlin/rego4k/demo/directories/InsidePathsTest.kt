package rego4k.demo.directories

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readText

/** A path from the browser names a file inside the bundle, or the demo refuses it. A write replaces the file in one step. */
class InsidePathsTest {
    @TempDir
    lateinit var root: Path

    private val bundle: Path get() = root.resolve("bundles/payments").createDirectories()

    @Test
    fun `a relative path names a file below the directory, also a file that does not exist yet`() {
        assertEquals(bundle.resolve("rego/a/policy.rego"), bundle.inside("rego/a/policy.rego"))
        assertEquals(bundle.resolve("examples/x.json"), bundle.inside("examples/x.json"))
    }

    @Test
    fun `an empty path, an absolute path, a backslash, an empty name, a dot and two dots are refused`() {
        for (path in listOf("", "/etc/passwd", "rego\\..\\..\\x", "rego//a.rego", "./a.rego", "rego/./a.rego", "..", "../other/a.rego", "rego/../../a.rego", "rego/")) {
            assertThrows<DirectoryException>(path) { bundle.inside(path) }
        }
    }

    @Test
    fun `a path through a symbolic link, or to one, is refused, because a link can point outside the bundle`() {
        val outside = root.resolve("outside").createDirectories()
        Files.createSymbolicLink(bundle.resolve("rego"), outside)
        Files.createSymbolicLink(bundle.resolve("README.md"), outside.resolve("README.md"))
        assertThrows<DirectoryException> { bundle.inside("rego/policy.rego") }
        assertThrows<DirectoryException> { bundle.inside("README.md") }
    }

    @Test
    fun `a write makes the directories, replaces the file, and leaves no temporary file`() {
        val file = bundle.inside("rego/a/policy.rego")
        file.writeAtomically("package a\n")
        file.writeAtomically("package b\n")
        assertEquals("package b\n", file.readText())
        assertEquals(listOf(file), file.parent.listDirectoryEntries())
    }
}
