package rego4k.bundles.files

/**
 * The bytes of a `policy.wasm` file in a bundle: a policy that `opa build -t wasm` compiled to WebAssembly.
 * rego4k does not run it. The bundle keeps it, so that a bundle that rego4k writes again is valid in OPA:
 * the `wasm` entries of the manifest must name the wasm modules of the bundle.
 */
class WasmModule(val bytes: ByteArray) {
    override fun equals(other: Any?) = other is WasmModule && bytes.contentEquals(other.bytes)

    override fun hashCode() = bytes.contentHashCode()

    companion object {
        const val FILE_NAME = "policy.wasm"
    }
}
