package rego4k.capabilities.contracts

import org.junit.jupiter.api.TestFactory
import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.capabilities.Case
import rego4k.capabilities.Engines
import rego4k.capabilities.Outcome.Errors
import rego4k.capabilities.Outcome.Result
import rego4k.capabilities.TestBundles.bundle
import rego4k.capabilities.TestBundles.unsafe
import rego4k.capabilities.contract
import rego4k.encodings.JsonReader
import rego4k.opa.capabilities.BundleBuilding
import rego4k.values.Value

/** The contract of [BundleBuilding]: `opa build -b .`. */
class BundleBuildingTest {
    /** The parts of a built bundle that OPA defines: the modules, the names of the data files, the data and the manifest. */
    private data class Built(val modules: Map<String, String>, val dataFiles: List<String>, val data: Value, val manifest: Value?)

    private fun built(bundle: Bundle) = Built(
        bundle.modules.entries.associate { (name, file) -> name.value to file.source },
        bundle.dataFiles.keys.map { it.value },
        bundle.data(Rego()),
        bundle.manifest?.let { JsonReader.parse(it.text) },
    )

    private val policy = "package authz\n\nallow if input.user == \"alice\"\n"
    private val sources = bundle("authz/policy.rego" to policy, "data.json" to """{"users": ["alice"]}""", "x/data.json" to """{"k": 1}""")

    private val cases = listOf(
        Case<BundleBuilding>(
            "a bundle with no manifest",
            Result(Built(mapOf("authz/policy.rego" to policy), listOf("data.json"), JsonReader.parse("""{"users": ["alice"], "x": {"k": 1}}"""),
                JsonReader.parse("""{"revision": "", "roots": [""], "rego_version": 1}"""))),
        ) { built(it.build(sources)) },
        Case(
            "a bundle with a manifest",
            Result(Built(mapOf("authz/policy.rego" to policy), listOf("data.json"), JsonReader.parse("""{"users": ["alice"], "x": {"k": 1}}"""),
                JsonReader.parse("""{"revision": "r1", "roots": ["authz", "users", "x"], "rego_version": 1, "metadata": {"a": 1}}"""))),
        ) { built(it.build(sources.copy(manifest = bundle(".manifest" to """{"revision": "r1", "roots": ["authz", "users", "x"], "metadata": {"a": 1}}""").manifest))) },
        Case("an unsafe var", Errors("bad/policy.rego:3: rego_unsafe_var_error: var y is unsafe")) { it.build(unsafe) },
    )

    @TestFactory
    fun `each engine builds as OPA does`() = contract(Engines.bundleBuilding, cases)
}
