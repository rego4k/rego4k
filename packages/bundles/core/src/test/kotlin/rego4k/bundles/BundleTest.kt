package rego4k.bundles

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.createSymbolicLinkPointingTo
import kotlin.io.path.inputStream
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import rego4k.Rego
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.bundles.archives.BundleArchive
import rego4k.bundles.errors.BundleException
import rego4k.bundles.files.DataFileName
import rego4k.stdlib.stdlib
import rego4k.values.*
import rego4k.yaml.yaml

class BundleTest {
    private val rego = Rego(Builtins.stdlib + Builtins.yaml)

    /** The example bundles. Gradle runs the tests in the directory of the module. */
    private val examples = Path.of("src/test/kotlin/rego4k/bundles/examples")
    private fun bytes(bundle: Bundle) = ByteArrayOutputStream().also { bundle.write(it) }.toByteArray()
    private fun allowed(bundle: Bundle, user: String) =
        rego.compile(bundle.modules).eval("data.authz.allow", Obj.of("user" to Str(user)), bundle.data(rego))

    @Test
    fun `reads a bundle that opa build wrote`() {
        val bundle = examples.resolve("opa-build.tar.gz").inputStream().use { Bundle.read(it) }
        assertEquals(setOf(RegoFileName("authz/policy.rego")), bundle.modules.keys)
        assertEquals(setOf(DataFileName("data.json")), bundle.dataFiles.keys)
        assertEquals(Str("r1"), bundle.manifest!!.value["revision"])
        assertEquals(Bool.TRUE, allowed(bundle, "alice"))
        assertEquals(Bool.FALSE, allowed(bundle, "bob"))
    }

    @Test
    fun `reads a bundle directory, with each data file at the path of its directory`() {
        val bundle = Bundle.read(examples.resolve("bundle-dir"))
        assertEquals(setOf(DataFileName("data.yaml"), DataFileName("roles/admin/data.json")), bundle.dataFiles.keys)
        assertEquals(Obj.of("limits" to Obj.of("max" to Num(3)), "roles" to Obj.of("admin" to Obj.of("users" to Arr(Str("alice"))))), bundle.data(rego))
        assertEquals(Bool.TRUE, allowed(bundle, "alice"))
    }

    /** As `opa build -b` does, the reader ignores a symbolic link to a file and to a directory. */
    @Test
    fun `reads no symbolic link in a bundle directory`(@TempDir tmp: Path) {
        val outside = tmp.resolve("outside").createDirectories()
        outside.resolve("q.rego").writeText("package q\n")
        outside.resolve("sub").createDirectories().resolve("data.json").writeText("{}")
        val dir = tmp.resolve("bundle").createDirectories()
        dir.resolve("p.rego").writeText("package p\n")
        dir.resolve("q.rego").createSymbolicLinkPointingTo(outside.resolve("q.rego"))
        dir.resolve("sub").createSymbolicLinkPointingTo(outside.resolve("sub"))
        assertEquals(bundleOf(mapOf("p.rego" to "package p\n")), Bundle.read(dir))
    }

    @Test
    fun `a bundle that it writes and reads again is the same bundle`() {
        val bundle = bundleOf(mapOf("a.rego" to "package a\n", "x/data.json" to "{}", "${"d/".repeat(60)}b.rego" to "package b\n"))
        assertEquals(bundle, Bundle.read(ByteArrayInputStream(bytes(bundle))))
    }

    @Test
    fun `the same bundle always gives the same bytes`() {
        val one = bundleOf(mapOf("a.rego" to "package a\n", "b.rego" to "package b\n"))
        val two = bundleOf(mapOf("b.rego" to "package b\n", "a.rego" to "package a\n"))
        assertArrayEquals(bytes(one), bytes(two))
    }

    @Test
    fun `data files that give different values at the same path are a conflict`() {
        val bundle = bundleOf(mapOf("data.json" to """{"a": {"b": 1}}""", "a/data.json" to """{"b": 2}"""))
        assertEquals("data.json conflicts with other data at data.a.b", assertThrows<BundleException> { bundle.data(rego) }.message)
    }

    @Test
    fun `data files that give objects at the same path merge`() {
        val bundle = bundleOf(mapOf("data.json" to """{"a": {"b": 1}}""", "a/data.json" to """{"c": 2}"""))
        assertEquals(Obj.of("a" to Obj.of("b" to Num(1), "c" to Num(2))), bundle.data(rego))
    }

    @Test
    fun `bundles that rego4k does not support cause an error`() {
        assertThrows<BundleException> { bundleOf(mapOf(".signatures.json" to "{}")) }
        assertThrows<BundleException> { bundleOf(mapOf("patch.json" to "{}")) }
        assertThrows<BundleException> { bundleOf(mapOf(".manifest" to """{"rego_version": 0}""", "a.rego" to "package a\n")) }
        assertThrows<BundleException> { bundleOf(mapOf(".manifest" to """{"file_rego_versions": {"/a.rego": 0}}""", "a.rego" to "package a\n")) }
    }

    @Test
    fun `a manifest, a signature file and a patch file must be at the root, as in OPA`() {
        for (path in listOf("x/.manifest", "x/.signatures.json", "x/patch.json")) {
            assertEquals("bundle file \"$path\" must be at the bundle root", assertThrows<BundleException> { bundleOf(mapOf(path to "{}")) }.message)
        }
        assertEquals(listOf(listOf("q")), bundleOf(mapOf("a/../.manifest" to """{"roots": ["q"]}""")).roots.paths)
        val e = assertThrows<BundleException> { bundleOf(mapOf(".manifest" to "{}", "a/../.manifest" to "{}")) }
        assertEquals("bundle contains multiple manifest files: \".manifest\" and \"a/../.manifest\"", e.message)
    }

    /** A `.tar.gz` file with an entry for each of [files]. A path can occur more than one time. */
    private fun archive(vararg files: Pair<String, String>) =
        ByteArrayOutputStream().also { out -> BundleArchive.write(files.map { (path, text) -> path to text.toByteArray() }, out) }.toByteArray()

    /** The results come from OPA 1.23.0: `opa eval -b` and `opa build -b` give the same data. */
    @Test
    fun `data files at the same path merge, as in OPA`() {
        val bundle = Bundle.read(ByteArrayInputStream(archive("data.json" to """{"a": 1}""", "data.json" to """{"b": {"c": 2}}""", "./data.json" to """{"b": {"d": 3}}""")))
        assertEquals(Obj.of("a" to Num(1), "b" to Obj.of("c" to Num(2), "d" to Num(3))), bundle.data(rego))
        assertEquals(bundle, Bundle.read(ByteArrayInputStream(bytes(bundle))))
    }

    @Test
    fun `data files at the same path that set the same key are a conflict, as in OPA`() {
        val bundle = Bundle.read(ByteArrayInputStream(archive("data.json" to """{"a": 1}""", "data.json" to """{"a": 1}""")))
        assertEquals("data.json conflicts with other data at data.a", assertThrows<BundleException> { bundle.data(rego) }.message)
    }

    /** `opa build -b` gives this error. `opa eval -b` keeps the last module. [Bundle.of] tells why rego4k copies `opa build`. */
    @Test
    fun `two modules at the same path are an error, as in opa build`() {
        val e = assertThrows<BundleException> { Bundle.read(ByteArrayInputStream(archive("p.rego" to "package p\n", "/p.rego" to "package p\n"))) }
        assertEquals("duplicate module URL: p.rego", e.message)
    }

    @Test
    fun `two manifests at the same path are an error, as in OPA`() {
        val e = assertThrows<BundleException> { Bundle.read(ByteArrayInputStream(archive(".manifest" to "{}", ".manifest" to "{}"))) }
        assertEquals("bundle contains multiple manifest files: \".manifest\" and \".manifest\"", e.message)
    }
}
