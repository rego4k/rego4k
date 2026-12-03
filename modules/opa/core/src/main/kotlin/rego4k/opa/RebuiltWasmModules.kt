package rego4k.opa

import rego4k.bundles.shaking.WasmModules
import rego4k.bundles.shaking.withWasmOf
import rego4k.opa.capabilities.WasmBuilding

/**
 * The option of `Bundle.shake` that gives the shaken bundle new wasm modules: [wasm] compiles the shaken Rego to
 * WebAssembly for the entrypoints. The shaken bundle gets the wasm modules and the `wasm` entries of the manifest that
 * [wasm] builds. The other entries of its manifest do not change.
 * ```
 * val shaken = bundle.shake(rego, "authz/allow", wasm = WasmModules.rebuiltBy(Opa.cli()))
 * ```
 */
fun WasmModules.Companion.rebuiltBy(wasm: WasmBuilding): WasmModules =
    WasmModules { bundle, entrypoints -> bundle.withWasmOf(wasm.buildWasm(bundle, entrypoints)) }
