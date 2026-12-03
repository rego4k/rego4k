package rego4k.bundles.shaking

import rego4k.bundles.Bundle
import rego4k.bundles.files.Manifest

/**
 * What [shake] does with the wasm modules of a bundle. A wasm module is a `policy.wasm` file that `opa build -t wasm`
 * compiles from all the Rego of the bundle. rego4k cannot compile Rego to WebAssembly, so it cannot shake a wasm module.
 * Also, OPA rejects a bundle whose manifest names a wasm module that the bundle does not have. There are two options:
 * - [DROP], the default: the shaken bundle has no wasm modules and no `wasm` entries in its manifest. It is a plain
 *   Rego bundle, and its bytes depend only on the reachable Rego and data.
 * - `WasmModules.rebuiltBy(opa)` of `rego4k-opa-core`: an OPA builds new wasm modules from the shaken Rego, for
 *   example with `opa build -t wasm` (`Opa.cli()` of `rego4k-opa-command-line`).
 *
 * ```
 * val shaken = bundle.shake(rego, "authz/allow", wasm = WasmModules.rebuiltBy(Opa.cli()))
 * ```
 *
 * If the bundle has no wasm modules, [shake] does not use this option.
 */
fun interface WasmModules {
    /**
     * Gives [bundle] with the wasm modules for the [entrypoints]. [bundle] is a shaken bundle. It has no wasm modules,
     * and its manifest has no `wasm` entries.
     */
    fun addTo(bundle: Bundle, entrypoints: List<String>): Bundle

    companion object {
        /** Adds no wasm modules. The shaken bundle is a plain Rego bundle that rego4k and OPA accept. */
        val DROP = WasmModules { bundle, _ -> bundle }
    }
}

/**
 * This bundle with the wasm modules of [built] and the `wasm` entries of the manifest of [built], in place of its own.
 * The other entries of the manifest do not change. If neither manifest has `wasm` entries, the manifest stays as it is.
 * `withWasmOf(Bundle())` removes all the wasm modules and the `wasm` entries.
 */
fun Bundle.withWasmOf(built: Bundle): Bundle {
    val wasm = built.manifest?.wasm
    val manifest = if (manifest?.wasm == null && wasm == null) manifest else (manifest ?: Manifest("{}")).withWasm(wasm)
    return copy(manifest = manifest, wasmModules = built.wasmModules)
}
