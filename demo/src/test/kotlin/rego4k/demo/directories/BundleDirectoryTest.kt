package rego4k.demo.directories

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.demo.bundles.DemoMetadata
import rego4k.stdlib.stdlib
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.yaml.yaml
import java.nio.file.Path
import kotlin.io.path.readText
import rego4k.re2.Re2Engine

/** The layout of a directory of bundles: the two forms of a bundle, the examples, the README and the errors. */
class BundleDirectoryTest {
    @TempDir
    lateinit var root: Path

    private fun bundle(name: String) = DemoDirectory(root, writable = true).bundle(name)!!

    @Test
    fun `a loose bundle is the OPA bundle in rego, with subdirectories, data files at any depth and the manifest`() {
        root.payments().write("bundles/payments/rego/payments/limits/data.yaml" to "daily: 500\n")
        val payments = bundle("payments")
        assertFalse(payments.isArchive)
        val bundle = payments.bundle()
        assertEquals(listOf("payments/policy.rego"), bundle.modules.keys.map { it.value })
        assertEquals(Obj.of("payments" to Obj.of("limit" to Num(100), "limits" to Obj.of("daily" to Num(500)))), bundle.data(Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.yaml)))
        assertEquals(listOf("payments"), bundle.manifest!!.roots.paths.map { it.joinToString("/") })
        assertEquals(mapOf("small" to """{"amount": 5}"""), payments.examples())
        assertTrue(bundle.exampleInputs.isEmpty())
    }

    @Test
    fun `the metadata comes from the README and the manifest, or else from the name and the first module`() {
        root.payments().write("bundles/plain/rego/b.rego" to "package plain.b\n", "bundles/plain/rego/a.rego" to "package plain.a\n")
        val payments = DemoMetadata.of(bundle("payments"), bundle("payments").bundle())
        assertEquals(listOf("Payments", "The policy allows a small payment.", "payments/allow"), listOf(payments.title, payments.description, payments.decision))
        val plain = DemoMetadata.of(bundle("plain"), bundle("plain").bundle())
        assertEquals(listOf("plain", "", "plain/a", "data.plain.a"), listOf(plain.title, plain.description, plain.decision, plain.query))
    }

    @Test
    fun `a built bundle is bundle tar gz, with its examples and README next to it or inside it`() {
        root.writeArchive(
            "bundles/legacy/bundle.tar.gz",
            "/legacy/policy.rego" to "package legacy\n\nallow := true\n",
            "/examples/inside.input.json" to "{}",
            "/README.md" to "# Legacy inside\n",
        )
        root.write("bundles/legacy/examples/next.json" to """{"a": 1}""")
        val legacy = bundle("legacy")
        assertTrue(legacy.isArchive)
        assertEquals(listOf("legacy/policy.rego"), legacy.bundle().modules.keys.map { it.value })
        assertEquals(mapOf("examples/inside.input.json" to "{}"), legacy.bundle().exampleInputs)
        assertEquals(mapOf("next" to """{"a": 1}"""), legacy.examples())
        assertEquals("# Legacy inside\n", legacy.readme())
        root.write("bundles/legacy/README.md" to "# Legacy next to it\n")
        assertEquals("# Legacy next to it\n", legacy.readme())
    }

    @Test
    fun `a bundle with both forms, with no form, or with a rego file next to rego, is an error that names the directory`() {
        root.payments().writeArchive("bundles/payments/bundle.tar.gz", "/p.rego" to "package p\n")
        val both = assertThrows<DirectoryException> { bundle("payments").bundle() }
        assertEquals("${root.resolve("bundles/payments")} has both rego/ and bundle.tar.gz. Keep one of them.", both.message)
        root.write("bundles/empty/README.md" to "# Empty\n")
        assertEquals("${root.resolve("bundles/empty")} has no rego/ and no bundle.tar.gz", assertThrows<DirectoryException> { bundle("empty").bundle() }.message)
        root.write("bundles/stray/rego/a.rego" to "package a\n", "bundles/stray/b.rego" to "package b\n")
        assertTrue(assertThrows<DirectoryException> { bundle("stray").bundle() }.message!!.contains("has b.rego next to rego/"))
    }

    @Test
    fun `the bundles are below bundles, default first, without hidden directories, and each name is a bundle name`() {
        root.payments().write("bundles/default/rego/p.rego" to "package p\n", "bundles/.git/config" to "", "bundles/notes.txt" to "")
        assertEquals(listOf("default", "payments"), DemoDirectory(root, writable = true).bundles().map { it.name })
        root.write("bundles/no way/rego/p.rego" to "package p\n")
        assertThrows<DirectoryException> { DemoDirectory(root, writable = true).bundles() }
        assertTrue(assertThrows<DirectoryException> { DemoDirectory(root.resolve("bundles"), writable = true) }.message!!.endsWith("has no directory bundles/"))
    }

    @Test
    fun `a new bundle has a policy, an example and a README, and its name must be safe`() {
        root.payments()
        val directory = DemoDirectory(root, writable = true)
        val created = directory.create("card-fees")
        assertTrue(created.path.resolve("rego/policy.rego").readText().startsWith("package card_fees\n"))
        assertEquals(mapOf("example" to "{\n  \"user\": \"alice\"\n}\n"), created.examples())
        assertEquals("card-fees", DemoMetadata.of(created, created.bundle()).title)
        for (name in listOf("Payments", "../x", "-x", "1x", "a/b", "", "payments", "card-fees")) {
            assertThrows<DirectoryException> { directory.create(name) }
        }
        assertThrows<DirectoryException> { DemoDirectory(root, writable = false).create("other") }
        assertNull(directory.bundle("other"))
    }
}
