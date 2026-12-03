package rego4k.opa

import rego4k.bundles.Bundle

/**
 * What rego4k asks of OPA: an operation that rego4k cannot do itself. `rego4k-opa-command-line` gives an implementation
 * that runs the `opa` binary:
 * ```
 * val opa = Opa.cli()
 * val shaken = bundle.shake(rego, "authz/allow", wasm = WasmModules.rebuiltBy(opa))
 * ```
 */
interface Opa {
    /**
     * Compiles the Rego of [bundle] to WebAssembly for the [entrypoints], as `opa build -b -t wasm -e <entrypoint>...`
     * does. The result is the bundle that OPA builds. rego4k uses its wasm modules and the `wasm` entries of its
     * manifest (see `Bundle.withWasmOf`).
     *
     * If OPA cannot build the bundle, the function throws an [OpaException].
     */
    fun buildWasm(bundle: Bundle, entrypoints: List<String>): Bundle

    /** The companion has no members. Another module adds its implementation to it, for example `Opa.cli()`. */
    companion object
}
