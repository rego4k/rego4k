package rego4k.capabilities.contracts

import org.junit.jupiter.api.TestFactory
import rego4k.capabilities.Case
import rego4k.capabilities.Engines
import rego4k.capabilities.Outcome.Errors
import rego4k.capabilities.Outcome.Result
import rego4k.capabilities.TestBundles.authz
import rego4k.capabilities.contract
import rego4k.encodings.JsonReader
import rego4k.opa.capabilities.WasmBuilding
import rego4k.values.Arr
import rego4k.values.Obj

/** The contract of [WasmBuilding]: `opa build -t wasm`. */
class WasmBuildingTest {
    private val cases = listOf(
        Case<WasmBuilding>("the wasm module and its entrypoints", Result(listOf("/policy.wasm") to JsonReader.parse("""[{"entrypoint": "authz/allow", "module": "/policy.wasm"}]"""))) {
            val built = it.buildWasm(authz, listOf("authz/allow"))
            built.wasmModules.keys.toList() to (JsonReader.parse(built.manifest!!.text) as Obj)["wasm"] as Arr
        },
        Case("an entrypoint with no rule", Errors()) { it.buildWasm(authz, listOf("authz/nothing")) },
    )

    @TestFactory
    fun `each engine builds wasm as OPA does`() = contract(Engines.wasmBuilding, cases)
}
