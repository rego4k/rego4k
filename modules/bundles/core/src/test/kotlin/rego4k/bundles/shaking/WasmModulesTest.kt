package rego4k.bundles.shaking

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.bundles.bundleOf
import rego4k.bundles.errors.BundleException
import rego4k.bundles.files.Manifest
import rego4k.bundles.files.WasmModule
import rego4k.stdlib.stdlib
import rego4k.values.*
import rego4k.re2.Re2Engine

class WasmModulesTest {
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine))

    private val files = mapOf(
        "authz/policy.rego" to "package authz\n\nallow if input.user == \"alice\"\n\ndeny if input.user == \"bob\"\n",
    )

    private fun withWasm(manifest: String) = bundleOf(files + (".manifest" to manifest) + ("/policy.wasm" to "\u0000asm"))

    private val wasmManifest = """{"revision": "r1", "wasm": [{"entrypoint": "authz/allow", "module": "/policy.wasm"}]}"""

    @Test
    fun `by default, the shaken bundle has no wasm modules and no wasm entries in its manifest`() {
        val shaken = withWasm(wasmManifest).shake(rego, "authz/allow").bundle
        assertEquals(emptyMap<String, List<WasmModule>>(), shaken.wasmModules)
        assertEquals("""{"revision":"r1"}""", shaken.manifest?.text)
        assertEquals(shaken, Bundle.of(shaken.files()))
    }

    @Test
    fun `the option gets the shaken bundle without wasm, and the entrypoints, and gives the result`() {
        val built = Bundle(
            manifest = Manifest("""{"revision": "", "roots": [""], "wasm": [{"entrypoint": "authz/allow", "module": "/policy.wasm"}], "rego_version": 1}"""),
            wasmModules = mapOf("/policy.wasm" to listOf(WasmModule(byteArrayOf(1, 2, 3)))),
        )
        var received: Pair<Bundle, List<String>>? = null
        val rebuild = WasmModules { bundle, entrypoints -> received = bundle to entrypoints; bundle.withWasmOf(built) }

        val shaken = withWasm(wasmManifest).shake(rego, "authz/allow", wasm = rebuild).bundle

        assertEquals(listOf("authz/allow"), received?.second)
        assertEquals(emptyMap<String, List<WasmModule>>(), received?.first?.wasmModules)
        assertEquals(built.wasmModules, shaken.wasmModules)
        assertEquals("""{"revision":"r1","wasm":[{"entrypoint":"authz/allow","module":"/policy.wasm"}]}""", shaken.manifest?.text)
        assertEquals(shaken, Bundle.of(shaken.files()))
    }

    @Test
    fun `if the bundle has no wasm modules, the option has no effect and the manifest does not change`() {
        val manifest = """{"revision": "r1"}"""
        val shaken = bundleOf(files + (".manifest" to manifest)).shake(rego, "authz/allow", wasm = { _, _ -> error("not used") }).bundle
        assertEquals(manifest, shaken.manifest?.text)
    }

    @Test
    fun `a wasm key in any case is a wasm entry, as in OPA`() {
        val shaken = withWasm("""{"Wasm": [{"entrypoint": "authz/allow", "module": "/policy.wasm"}], "roots": ["authz"]}""").shake(rego, "authz/allow").bundle
        assertEquals("""{"roots":["authz"]}""", shaken.manifest?.text)
    }

    /** `opa build -t wasm` removes the rules of each entrypoint from the Rego, because the wasm module holds them. */
    @Test
    fun `a bundle with no Rego for a wasm entrypoint is an error, because the shaken bundle would not have the decision`() {
        val built = bundleOf(mapOf(
            "authz/policy.rego" to "package authz\n\nimport data.authz.allow\n",
            "data.json" to "{}",
            ".manifest" to wasmManifest,
            "/policy.wasm" to "\u0000asm",
        ))
        assertEquals(
            "the bundle has no Rego for the wasm entrypoint authz/allow. `opa build -t wasm` removes the rules of each entrypoint. Shake the bundle before `opa build -t wasm`",
            assertThrows<BundleException> { built.shake(rego, "authz/allow") }.message,
        )
    }

    @Test
    fun `wasm entries go into a bundle with no manifest`() {
        val built = Bundle(manifest = Manifest("""{"wasm": []}"""))
        assertEquals("""{"wasm":[]}""", Bundle().withWasmOf(built).manifest?.text)
        assertEquals(null, Bundle().withWasmOf(Bundle()).manifest)
    }
}
