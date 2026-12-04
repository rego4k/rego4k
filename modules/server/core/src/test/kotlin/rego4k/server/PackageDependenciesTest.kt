package rego4k.server

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import org.junit.jupiter.api.Test

class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.server")

    /**
     * The packages of the module are layers. From the bottom up, the layers are these:
     * - `api`, `bundles`, `mounts` and `filters`: the plumbing of OPA's REST API, the bundles that a server hosts, the
     *   mount of a handler below a path, and the filters of a server on the internet. They do not know each other.
     * - `server`: `DecisionServer` and `ServerModule`.
     */
    @Test
    fun `the packages of the module are layers`() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
            .layer("server").definedBy("rego4k.server")
            .layer("api").definedBy("rego4k.server.api..")
            .layer("bundles").definedBy("rego4k.server.bundles..")
            .layer("mounts").definedBy("rego4k.server.mounts..")
            .layer("filters").definedBy("rego4k.server.filters..")
            .whereLayer("server").mayNotBeAccessedByAnyLayer()
            .whereLayer("api").mayOnlyBeAccessedByLayers("server")
            .whereLayer("bundles").mayNotBeAccessedByAnyLayer()
            .whereLayer("mounts").mayNotBeAccessedByAnyLayer()
            .whereLayer("filters").mayNotBeAccessedByAnyLayer()
            .check(module)
    }
}
