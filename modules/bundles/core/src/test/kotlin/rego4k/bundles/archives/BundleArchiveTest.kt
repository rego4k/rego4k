package rego4k.bundles.archives

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText

/** `BundleArchive.read` gives the files of a directory in the order of OPA's walk, on each file system. */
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
}
