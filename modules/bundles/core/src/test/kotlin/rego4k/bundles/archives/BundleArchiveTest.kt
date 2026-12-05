package rego4k.bundles.archives

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import rego4k.bundles.errors.BundleException
import java.io.ByteArrayOutputStream
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

class BundleArchiveTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun `the files of a directory come in the order of OPA's walk`() {
        for (path in listOf("b.rego", "a-b/x.rego", "a/y/z.rego", "a/x.rego", "A.rego")) {
            dir.resolve(path).also { it.parent.createDirectories() }.writeText(path)
        }
        val files = BundleArchive.read(dir)
        assertEquals(listOf("/A.rego", "/a/x.rego", "/a/y/z.rego", "/a-b/x.rego", "/b.rego"), files.map { it.first })
        assertEquals(files.map { it.first.removePrefix("/") }, files.map { String(it.second) })
    }

    /** OPA reserved memory for the size in the header, before it read the file (#9682). */
    @Test
    fun `a tar header with a size that the file does not have is an error`() {
        val archive = ByteArrayOutputStream().also { Tar.write(listOf("data.json" to "{}".toByteArray()), it) }.toByteArray()
        // The size is an octal number at offset 124 of the header: 2^31, 2^32 + 2 and the largest one.
        for (size in listOf("20000000000", "40000000002", "77777777777")) {
            size.toByteArray().copyInto(archive, 124)
            assertThrows<BundleException>(size) { Tar.read(archive.inputStream()) }
        }
        assertThrows<BundleException> { Tar.read(archive.copyOf(100).inputStream()) }
    }
}
