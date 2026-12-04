package rego4k.opa

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.bundles.files.Manifest
import rego4k.bundles.files.WasmModule
import rego4k.bundles.shaking.WasmModules
import rego4k.bundles.shaking.shake
import rego4k.opa.capabilities.WasmBuilding
import rego4k.stdlib.stdlib
import rego4k.re2.Re2Engine

class RebuiltWasmModulesTest {
    private val bundle = Bundle.of(listOf(
        "authz/policy.rego" to "package authz\n\nallow if input.user == \"alice\"\n\ndeny if input.user == \"bob\"\n",
        ".manifest" to """{"revision": "r1", "wasm": [{"entrypoint": "authz/allow", "module": "/policy.wasm"}]}""",
        "/policy.wasm" to "old",
    ).map { (path, text) -> path to text.toByteArray() })

    /** A [WasmBuilding] that records what it gets, and gives a fixed wasm module. */
    private class FakeOpa : WasmBuilding {
        val received = mutableListOf<Pair<Bundle, List<String>>>()

        override fun buildWasm(bundle: Bundle, entrypoints: List<String>): Bundle {
            received += bundle to entrypoints
            return Bundle(
                manifest = Manifest("""{"revision": "", "roots": [""], "wasm": [{"entrypoint": "authz/allow", "module": "/policy.wasm"}], "rego_version": 1}"""),
                wasmModules = mapOf("/policy.wasm" to listOf(WasmModule("new".toByteArray()))),
            )
        }
    }

    @Test
    fun `the shaken bundle gets the wasm modules and the wasm entries that the Opa builds from the shaken Rego`() {
        val opa = FakeOpa()
        val shaken = bundle.shake(Rego(Builtins.Pure.stdlib(Re2Engine)), "authz/allow", wasm = WasmModules.rebuiltBy(opa)).bundle

        val (sent, entrypoints) = opa.received.single()
        assertEquals(listOf("authz/allow"), entrypoints)
        assertEquals("package authz\n\nallow if input.user == \"alice\"\n", sent.modules.values.single().source)
        assertEquals(emptyMap<String, List<WasmModule>>(), sent.wasmModules)
        assertEquals(mapOf("/policy.wasm" to listOf(WasmModule("new".toByteArray()))), shaken.wasmModules)
        assertEquals("""{"revision":"r1","wasm":[{"entrypoint":"authz/allow","module":"/policy.wasm"}]}""", shaken.manifest?.text)
    }
}
