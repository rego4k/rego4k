package rego4k.opa.capabilities

import rego4k.bundles.Bundle

/** The compile of Rego to WebAssembly, as `opa build -t wasm` does it. rego4k cannot do it, so only OPA gives it. */
interface WasmBuilding {
    /**
     * Compiles the Rego of [bundle] to WebAssembly for the [entrypoints], as `opa build -b -t wasm -e <entrypoint>...`
     * does. The result is the bundle that OPA builds. rego4k uses its wasm modules and the `wasm` entries of its
     * manifest (see `Bundle.withWasmOf`).
     *
     * If OPA cannot build the bundle, the function throws an [rego4k.opa.OpaException].
     */
    fun buildWasm(bundle: Bundle, entrypoints: List<String>): Bundle
}
