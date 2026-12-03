package rego4k.opa

import rego4k.bundles.shaking.WasmModules
import rego4k.bundles.shaking.withWasmOf

/**
 * The option of `Bundle.shake` that gives the shaken bundle new wasm modules: [opa] compiles the shaken Rego to
 * WebAssembly for the entrypoints. The shaken bundle gets the wasm modules and the `wasm` entries of the manifest that
 * [opa] builds. The other entries of its manifest do not change.
 * ```
 * val shaken = bundle.shake(rego, "authz/allow", wasm = WasmModules.rebuiltBy(Opa.cli()))
 * ```
 */
fun WasmModules.Companion.rebuiltBy(opa: Opa): WasmModules =
    WasmModules { bundle, entrypoints -> bundle.withWasmOf(opa.buildWasm(bundle, entrypoints)) }
