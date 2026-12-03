package rego4k.opa

import rego4k.opa.capabilities.PartialEvaluation
import rego4k.opa.capabilities.WasmBuilding

/**
 * All the capabilities of the `opa` binary: the [Toolchain], the compile of Rego to WebAssembly ([WasmBuilding]) and
 * partial evaluation ([PartialEvaluation]). `rego4k-opa-command-line` gives the implementation that runs the binary:
 * ```
 * val opa = Opa.cli()
 * val shaken = bundle.shake(rego, "authz/allow", wasm = WasmModules.rebuiltBy(opa))
 * ```
 */
interface Opa : Toolchain, WasmBuilding, PartialEvaluation {
    /** The companion has no members. Another module adds its implementation to it, for example `Opa.cli()`. */
    companion object
}
