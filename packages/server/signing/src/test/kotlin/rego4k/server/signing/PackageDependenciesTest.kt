package rego4k.server.signing

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import org.junit.jupiter.api.Test

class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.server.signing")

    /**
     * The module uses the public API of `rego4k-server-policies`: `ServerModule`, the bundles (`policies`) and the
     * plumbing of the contract (`api`). It does not use the module `opa` of the policies.
     */
    @Test
    fun `the module uses the server, the bundles and the plumbing of the contract`() {
        classes().that().resideInAPackage("rego4k.server.signing..")
            .should().onlyDependOnClassesThat(
                resideOutsideOfPackage("rego4k.server..")
                    .or(resideInAnyPackage("rego4k.server", "rego4k.server.signing..", "rego4k.server.api..", "rego4k.server.bundles..")),
            )
            .check(module)
    }
}
