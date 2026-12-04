package rego4k.bundles.files

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.bundles.bundleOf
import rego4k.bundles.errors.BundleException

/** The expected results and messages come from `opa build -b` of OPA 1.23.0. */
class ManifestTest {
    private fun error(manifest: String) = assertThrows<BundleException> { Manifest(manifest) }.message

    @Test
    fun `the example entrypoints are the strings of metadata entrypoints, in their order`() {
        assertEquals(listOf("a/decision", "a/allow"), Manifest("""{"metadata": {"entrypoints": ["a/decision", 1, "a/allow"]}}""").exampleEntrypoints)
        assertEquals(emptyList<String>(), Manifest("""{"metadata": {"entrypoints": "a"}}""").exampleEntrypoints)
        assertEquals(emptyList<String>(), Manifest("""{"roots": ["a"]}""").exampleEntrypoints)
    }

    @Test
    fun `a field with the wrong type is an error, with the message of Go`() {
        val decode = "bundle load failed on manifest decode: json: cannot unmarshal"
        for ((manifest, message) in listOf(
            """{"roots": "p"}""" to "string into Go struct field Manifest.roots of type []string",
            """{"roots": [1]}""" to "number into Manifest.roots.0 of type string",
            """{"revision": 5}""" to "number into Go struct field Manifest.revision of type string",
            """{"rego_version": "1"}""" to "string into Go struct field Manifest.rego_version of type int",
            """{"rego_version": 0.0}""" to "number 0.0 into Go struct field Manifest.rego_version of type int",
            """{"rego_version": 1e0}""" to "number 1e0 into Go struct field Manifest.rego_version of type int",
            """{"metadata": 5}""" to "number into Go struct field Manifest.metadata of type map[string]interface {}",
            """{"generated": 1}""" to "number into Go struct field Manifest.generated of type bool",
            """{"file_rego_versions": [1]}""" to "array into Go struct field Manifest.file_rego_versions of type map[string]int",
            """{"file_rego_versions": {"a/*.rego": "x"}}""" to "string into Go struct field Manifest.file_rego_versions.a~1*.rego of type int",
            """{"wasm": {}}""" to "object into Go struct field Manifest.wasm of type []bundle.WasmResolver",
            """{"wasm": [1]}""" to "number into Manifest.wasm.0 of type bundle.WasmResolver",
            """{"wasm": [{"entrypoint": 1}]}""" to "number into Go struct field Manifest.wasm.0.entrypoint of type string",
            """[]""" to "array into Go value of type bundle.Manifest",
        )) assertEquals("$decode $message", error(manifest), manifest)
    }

    /** Go sets the field for each key in the order of the text. Thus the last key counts, and each key must have the type of the field. */
    @Test
    fun `of two keys that select one field, the last key in the text counts, as in Go`() {
        assertEquals(listOf(listOf("b")), Manifest("""{"roots": ["a"], "Roots": ["b"]}""").roots.paths)
        assertEquals(listOf(listOf("a")), Manifest("""{"Roots": ["b"], "roots": ["a"]}""").roots.paths)
        assertEquals(Roots.ALL.paths, Manifest("""{"roots": ["b"], "Roots": null}""").roots.paths)
        assertEquals(null, Manifest("""{"rego_version": 5, "Rego_Version": null}""").regoVersion("p.rego"))
        Manifest("""{"wasm": [{"Module": "x", "module": "policy.wasm", "entrypoint": "p"}]}""").checkWasm(setOf("policy.wasm"))
        val wasm = assertThrows<BundleException> { Manifest("""{"wasm": [{"module": "policy.wasm", "Module": "x", "entrypoint": "p"}]}""").checkWasm(setOf("policy.wasm")) }
        assertEquals("manifest references wasm module 'x' but the module file does not exist", wasm.message)
    }

    @Test
    fun `each key that selects a field must have the type of the field, as in Go`() {
        val decode = "bundle load failed on manifest decode: json: cannot unmarshal"
        for ((manifest, message) in listOf(
            """{"roots": ["a"], "ROOTS": 5}""" to "number into Go struct field Manifest.ROOTS of type []string",
            """{"ROOTS": 5, "roots": ["a"]}""" to "number into Go struct field Manifest.ROOTS of type []string",
            """{"roots": 5, "roots": ["a"]}""" to "number into Go struct field Manifest.roots of type []string",
            """{"ROOTS": [1]}""" to "number into Manifest.ROOTS.0 of type string",
        )) assertEquals("$decode $message", error(manifest), manifest)
    }

    /** Go reads all the members, and reports the type error that comes first in the text. */
    @Test
    fun `of two type errors, the first in the text counts, as in Go`() {
        val decode = "bundle load failed on manifest decode: json: cannot unmarshal"
        for ((manifest, message) in listOf(
            """{"revision": 5, "roots": 5}""" to "number into Go struct field Manifest.revision of type string",
            """{"roots": 5, "revision": 5}""" to "number into Go struct field Manifest.roots of type []string",
            """{"roots": [1], "revision": 5}""" to "number into Manifest.roots.0 of type string",
            """{"wasm": [{"module": 5, "entrypoint": 6}]}""" to "number into Go struct field Manifest.wasm.0.module of type string",
            """{"wasm": [{"entrypoint": 6, "module": 5}]}""" to "number into Go struct field Manifest.wasm.0.entrypoint of type string",
            """{"file_rego_versions": {"a": "x"}, "revision": 5}""" to "string into Go struct field Manifest.file_rego_versions.a of type int",
        )) assertEquals("$decode $message", error(manifest), manifest)
    }

    @Test
    fun `a key selects a field without case, and the text after the object has no effect`() {
        assertEquals(listOf(listOf("p")), Manifest("""{"Revision": "x", "ROOTS": ["p"]} x""").roots.paths)
        assertEquals(Roots.ALL.paths, Manifest("""{"roots": null, "foo": 1}""").roots.paths)
    }

    @Test
    fun `an unknown Rego version is an error`() {
        assertEquals("manifest has unknown rego-version 3", error("""{"rego_version": 3}"""))
        assertEquals("manifest has unknown rego-version 3 for file '/p.rego'", error("""{"file_rego_versions": {"/p.rego": 3}}"""))
    }

    /** OPA checks the roots, then `rego_version`, then `file_rego_versions`. It names two roots in the order of the manifest. */
    @Test
    fun `the checks of the manifest come in the order of OPA`() {
        assertEquals("manifest has overlapped roots: 'a' and 'a/b'", error("""{"rego_version": 5, "roots": ["a", "a/b"]}"""))
        assertEquals("manifest has overlapped roots: 'a/b' and 'a'", error("""{"roots": ["a/b", "a"]}"""))
        assertEquals("manifest has unknown rego-version 5", error("""{"file_rego_versions": {"x": 7}, "rego_version": 5}"""))
    }

    @Test
    fun `the Rego version of a module comes from the first pattern that matches its path with a slash at the start`() {
        val manifest = Manifest("""{"rego_version": 1, "file_rego_versions": {"/v0/*.rego": 0, "/{a,b}/[!x]?.rego": 2}}""")
        assertEquals(0L, manifest.regoVersion("v0/a/b.rego"))
        assertEquals(2L, manifest.regoVersion("b/yz.rego"))
        assertEquals(1L, manifest.regoVersion("b/xz.rego"))
        assertEquals(1L, manifest.regoVersion("p.rego"))
    }

    @Test
    fun `a v0 pattern that matches no module has no effect`() {
        bundleOf(mapOf(".manifest" to """{"file_rego_versions": {"/nomatch/*.rego": 0}}""", "p.rego" to "package p\n"))
        assertThrows<BundleException> { bundleOf(mapOf(".manifest" to """{"file_rego_versions": {"*.rego": 0}}""", "p.rego" to "package p\n")) }
    }
}
