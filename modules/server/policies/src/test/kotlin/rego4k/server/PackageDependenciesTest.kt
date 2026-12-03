package rego4k.server

import com.tngtech.archunit.core.domain.JavaClass.Predicates.equivalentTo
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import org.junit.jupiter.api.Test

class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.server.opa")

    /**
     * The module `OpaApi` uses the public API of `rego4k-server-core`: `ServerModule`, the hosted bundles (`bundles`) and
     * the plumbing of the contract (`api`). It does not use `DecisionServer` or `Mount`: the application puts the module
     * on a server.
     */
    @Test
    fun `the module uses the module API, the bundles and the plumbing of the contract`() {
        classes().that().resideInAPackage("rego4k.server.opa..")
            .should().onlyDependOnClassesThat(
                resideOutsideOfPackage("rego4k.server..")
                    .or(resideInAnyPackage("rego4k.server.opa..", "rego4k.server.api..", "rego4k.server.bundles.."))
                    .or(equivalentTo(ServerModule::class.java)),
            )
            .check(module)
    }
}
