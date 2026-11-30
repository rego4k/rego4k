package rego4k.bundles

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.builtin.Builtins
import rego4k.stdlib.stdlib
import rego4k.values.*
import rego4k.yaml.yaml
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Path

class BundleTest {
    private val rego = Rego(Builtins.stdlib + Builtins.yaml)

    private fun resource(name: String) = javaClass.getResource("/$name")!!
    private fun bytes(bundle: Bundle) = ByteArrayOutputStream().also { bundle.write(it) }.toByteArray()
    private fun allowed(bundle: Bundle, user: String) =
        rego.compile(bundle.modules).eval("data.authz.allow", Obj.of("user" to Str(user)), bundle.data(rego))

    @Test
    fun `reads a bundle that opa build wrote`() {
        val bundle = resource("opa-build.tar.gz").openStream().use { Bundle.read(it) }
        assertEquals(setOf(".manifest", "authz/policy.rego", "data.json"), bundle.files.keys)
        assertEquals(Str("r1"), bundle.manifest["revision"])
        assertEquals(Bool.TRUE, allowed(bundle, "alice"))
        assertEquals(Bool.FALSE, allowed(bundle, "bob"))
    }

    @Test
    fun `reads a bundle directory, with each data file at the path of its directory`() {
        val bundle = Bundle.read(Path.of(resource("bundle-dir").toURI()))
        assertEquals(setOf(".manifest", "authz/policy.rego", "data.yaml", "roles/admin/data.json"), bundle.files.keys)
        assertEquals(Obj.of("limits" to Obj.of("max" to Num(3)), "roles" to Obj.of("admin" to Obj.of("users" to Arr(Str("alice"))))), bundle.data(rego))
        assertEquals(Bool.TRUE, allowed(bundle, "alice"))
    }

    @Test
    fun `a bundle that it writes and reads again is the same bundle`() {
        val bundle = Bundle(mapOf("a.rego" to "package a\n", "x/data.json" to "{}", "${"d/".repeat(60)}b.rego" to "package b\n"))
        assertEquals(bundle, Bundle.read(ByteArrayInputStream(bytes(bundle))))
    }

    @Test
    fun `the same bundle always gives the same bytes`() {
        val one = Bundle(mapOf("a.rego" to "package a\n", "b.rego" to "package b\n"))
        val two = Bundle(mapOf("b.rego" to "package b\n", "a.rego" to "package a\n"))
        assertArrayEquals(bytes(one), bytes(two))
    }

    @Test
    fun `data files that give different values at the same path are a conflict`() {
        val bundle = Bundle(mapOf("data.json" to """{"a": {"b": 1}}""", "a/data.json" to """{"b": 2}"""))
        assertEquals("data.json conflicts with other data at data.a.b", assertThrows<BundleException> { bundle.data(rego) }.message)
    }

    @Test
    fun `data files that give objects at the same path merge`() {
        val bundle = Bundle(mapOf("data.json" to """{"a": {"b": 1}}""", "a/data.json" to """{"c": 2}"""))
        assertEquals(Obj.of("a" to Obj.of("b" to Num(1), "c" to Num(2))), bundle.data(rego))
    }

    @Test
    fun `bundles that rego4k does not support cause an error`() {
        assertThrows<BundleException> { Bundle(mapOf(".signatures.json" to "{}")) }
        assertThrows<BundleException> { Bundle(mapOf("patch.json" to "{}")) }
        assertThrows<BundleException> { Bundle(mapOf(".manifest" to """{"rego_version": 0}""")) }
        assertThrows<BundleException> { Bundle(mapOf(".manifest" to """{"file_rego_versions": {"a.rego": 0}}""")) }
    }
}
