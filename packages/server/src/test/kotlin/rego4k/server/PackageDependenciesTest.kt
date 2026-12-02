package rego4k.server

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import org.junit.jupiter.api.Test

class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.server")

    /**
     * The packages of the module are layers. From the bottom up, the layers are these:
     * - `api` and `policies`: the requests, responses and errors of OPA's REST API, and the policy that the server hosts.
     *   They do not know each other.
     * - `server`: the `DecisionServer` and `main`.
     */
    @Test
    fun `the packages of the module are layers`() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
            .layer("server").definedBy("rego4k.server")
            .layer("api").definedBy("rego4k.server.api..")
            .layer("policies").definedBy("rego4k.server.policies..")
            .whereLayer("server").mayNotBeAccessedByAnyLayer()
            .whereLayer("api").mayOnlyBeAccessedByLayers("server")
            .whereLayer("policies").mayOnlyBeAccessedByLayers("server")
            .check(module)
    }
}
