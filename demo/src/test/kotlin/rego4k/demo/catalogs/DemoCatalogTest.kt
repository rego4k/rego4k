package rego4k.demo.catalogs

import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import rego4k.debugger.catalogs.FileChange
import rego4k.debugger.catalogs.SaveException
import rego4k.debugger.signals.SourceFile
import rego4k.demo.Demo
import rego4k.demo.directories.DemoDirectory
import rego4k.demo.directories.payments
import rego4k.demo.directories.write
import rego4k.demo.directories.writeArchive
import rego4k.demo.watches.DirectoryWatch
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText

/** The catalog of a directory: the files of the pages, a save to the right file, the refusals, and the reload of the server. */
class DemoCatalogTest {
    @TempDir
    lateinit var root: Path

    private val demo by lazy { Demo(DemoDirectory(root, writable = true)) }
    private val catalog get() = demo.catalog

    private fun file(name: String) = catalog.files("payments")!!.single { it.name == name }

    private fun change(name: String, text: String) = file(name).let { FileChange.Write(it.copy(text = text), it.hash) }

    /** The limit of the bundle `payments` that the decision server gives now. */
    private fun limit() = demo(Request(POST, "/bundles/payments/v1/data/payments/limit").body("""{"input": {}}""")).bodyString()

    @Test
    fun `the files of a bundle are its OPA bundle and the examples next to it, as example inputs`() {
        root.payments()
        assertEquals(listOf("payments/policy.rego", "payments/data.json", "examples/small.input.json"), catalog.files("payments")!!.map { it.name })
        assertNull(catalog.files("other"))
        assertEquals(listOf("payments"), catalog.bundles().map { it.name })
    }

    @Test
    fun `a save writes each file where the page read it, and a new file below rego, and the server reloads the bundle`() {
        root.payments()
        assertEquals("""{"result":100}""", limit())
        val message = catalog.save(
            "payments",
            listOf(
                change("payments/data.json", """{"limit": 200}"""),
                change("examples/small.input.json", """{"amount": 6}"""),
                FileChange.Write(SourceFile("payments/fees.rego", "package payments\n\nfee := 1\n"), null),
                FileChange.Write(SourceFile("examples/large.input.json", """{"amount": 500}"""), null),
            ),
        )
        assertEquals("Saved rego/payments/data.json, examples/small.json, rego/payments/fees.rego, examples/large.json.", message)
        assertEquals("""{"amount": 500}""", root.resolve("bundles/payments/examples/large.json").readText())
        assertEquals("package payments\n\nfee := 1\n", root.resolve("bundles/payments/rego/payments/fees.rego").readText())
        assertEquals("""{"result":200}""", limit())
    }

    @Test
    fun `a save deletes the file of a deleted file of the page, and a rename moves a file`() {
        root.payments()
        val policy = file("payments/policy.rego")
        val small = file("examples/small.input.json")
        val message = catalog.save(
            "payments",
            listOf(
                FileChange.Delete(small.name, small.hash),
                FileChange.Delete(policy.name, policy.hash),
                FileChange.Write(policy.copy(name = "rules/policy.rego"), null),
            ),
        )
        assertEquals("Saved rego/rules/policy.rego. Deleted examples/small.json, rego/payments/policy.rego.", message)
        assertEquals(listOf("rules/policy.rego", "payments/data.json"), catalog.files("payments")!!.map { it.name })
        assertEquals(policy.text, root.resolve("bundles/payments/rego/rules/policy.rego").readText())
        assertEquals("""{"result":100}""", limit())
    }

    @Test
    fun `a save does not delete a file that changed on the disk, and it changes no other file`() {
        root.payments()
        val policy = file("payments/policy.rego")
        root.write("bundles/payments/rego/payments/policy.rego" to "package payments\n\nallow := false\n")
        val changed = assertThrows<SaveException> {
            catalog.save("payments", listOf(FileChange.Delete(policy.name, policy.hash), FileChange.Write(policy.copy(name = "rules/policy.rego"), null)))
        }
        assertTrue(changed.message!!.startsWith("rego/payments/policy.rego changed on the disk since the page read it.")) { changed.message }
        assertTrue(root.resolve("bundles/payments/rego/payments/policy.rego").exists())
        assertTrue(!root.resolve("bundles/payments/rego/rules/policy.rego").exists())
    }

    @Test
    fun `a module that does not compile is saved, and the server keeps the last policy`() {
        root.payments()
        val message = catalog.save("payments", listOf(change("payments/policy.rego", "package payments\n\nallow if {\n")))
        assertTrue(message.startsWith("Saved rego/payments/policy.rego. The decision server keeps the last policy of the bundle: ")) { message }
        assertEquals("package payments\n\nallow if {\n", file("payments/policy.rego").text)
        assertEquals("""{"result":100}""", limit())
    }

    @Test
    fun `a file that changed on the disk, or a new file that exists, is not saved, and no other file is written`() {
        root.payments()
        val changes = listOf(change("payments/policy.rego", "package payments\n"), change("payments/data.json", """{"limit": 1}"""))
        root.write("bundles/payments/rego/payments/data.json" to """{"limit": 300}""")
        val changed = assertThrows<SaveException> { catalog.save("payments", changes) }
        assertTrue(changed.message!!.startsWith("rego/payments/data.json changed on the disk since the page read it.")) { changed.message }
        assertTrue(file("payments/policy.rego").text.contains("allow if"))
        val exists = assertThrows<SaveException> { catalog.save("payments", listOf(FileChange.Write(SourceFile("examples/small.input.json", "{}"), null))) }
        assertEquals("examples/small.json already exists. Give the file another name.", exists.message)
    }

    @Test
    fun `a JSON document in another format is the same file`() {
        root.payments()
        val small = file("examples/small.input.json")
        root.write("bundles/payments/examples/small.json" to "{\n    \"amount\":   5\n}\n")
        catalog.save("payments", listOf(FileChange.Write(small.copy(text = """{"amount": 7}"""), small.hash)))
        assertEquals("""{"amount": 7}""", root.resolve("bundles/payments/examples/small.json").readText())
    }

    @Test
    fun `a path from the page that leaves the bundle, and a YAML data file, are refused`() {
        root.payments().write("bundles/payments/rego/payments/limits/data.yaml" to "daily: 500\n")
        for (name in listOf("../escape.rego", "payments/../../../escape.rego", "/tmp/escape.rego")) {
            assertThrows<SaveException>(name) { catalog.save("payments", listOf(FileChange.Write(SourceFile(name, "package x\n"), null))) }
        }
        assertTrue(!root.resolve("bundles/escape.rego").exists() && !root.resolve("escape.rego").exists())
        val yaml = assertThrows<SaveException> { catalog.save("payments", listOf(change("payments/limits/data.json", """{"daily": 1}"""))) }
        assertEquals("The demo cannot save the YAML data file rego/payments/limits/data.yaml. Change it in another editor.", yaml.message)
    }

    @Test
    fun `a built bundle and the built-in bundles are read-only`() {
        root.payments().writeArchive("bundles/legacy/bundle.tar.gz", "/legacy/policy.rego" to "package legacy\n\nallow := true\n")
        assertNull(catalog.readOnly("payments"))
        assertEquals("The bundle is bundle.tar.gz, and the demo cannot change it. Change its sources, and build it again.", catalog.readOnly("legacy"))
        assertThrows<SaveException> { catalog.save("legacy", listOf(FileChange.Write(SourceFile("legacy/policy.rego", "package legacy\n"), null))) }
        assertTrue(Demo().catalog.readOnly("default")!!.startsWith("The demo shows its built-in bundles, and they are read-only."))
    }

    @Test
    fun `a new bundle is hosted at once`() {
        root.payments()
        assertNull(catalog.create("card-fees"))
        assertEquals("""{"result":false}""", demo(Request(POST, "/bundles/card-fees/v1/data/card_fees/allow").body("""{"input": {}}""")).bodyString())
    }

    @Test
    fun `the watch reloads a bundle that another editor changed, and hosts a new bundle`() {
        root.payments()
        val errors = mutableListOf<String>()
        val watch = DirectoryWatch(DemoDirectory(root, writable = true), catalog, errors::add)
        root.write("bundles/payments/rego/payments/data.json" to """{"limit": 1000}""")
        root.write("bundles/other/rego/other.rego" to "package other\n\nx := 1\n")
        // The modification time of a file can have a resolution of 1 s, so the size of the file changes too.
        watch.check()
        assertEquals("""{"result":1000}""", limit())
        assertEquals("""{"result":1}""", demo(Request(POST, "/bundles/other/v1/data/other/x").body("""{"input": {}}""")).bodyString())
        root.write("bundles/other/rego/other.rego" to "package other\n\nx := \n")
        watch.check()
        assertEquals(1, errors.size, errors.toString())
        assertTrue(errors.single().startsWith(root.resolve("bundles/other").toString())) { errors.toString() }
    }
}
