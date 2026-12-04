package rego4k.server.shaking

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackages
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import org.junit.jupiter.api.Test

class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.server.shaking")

    /**
     * The module uses the public API of the server (`ServerModule`, the bundles, the plumbing of the contract, `Mount` and the design
     * tokens)
     * and the parts of the debugger that show files: the components, the models, the explorer, the colours, the files and
     * the scripts of the pages (the Datastar client and the web components). It does not use the replays of the debugger.
     */
    @Test
    fun `the module uses the server and the parts of the debugger that show files`() {
        classes().that().resideInAPackage("rego4k.server.shaking..")
            .should().onlyDependOnClassesThat(
                resideOutsideOfPackages("rego4k.server..", "rego4k.debugger..").or(
                    resideInAnyPackage(
                        "rego4k.server", "rego4k.server.shaking..", "rego4k.server.api..", "rego4k.server.bundles..", "rego4k.server.mounts..", "rego4k.server.styles..",
                        "rego4k.debugger.components..", "rego4k.debugger.models..", "rego4k.debugger.pages..", "rego4k.debugger.colours..",
                        "rego4k.debugger.signals..", "rego4k.debugger.scripts..",
                    ),
                ),
            )
            .check(module)
    }

    /** The module holds the API (`api`) and the page (`pages`). Neither uses the other. `TreeShaking` puts them in one module. */
    @Test
    fun `the API and the page are separate`() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
            .layer("module").definedBy("rego4k.server.shaking")
            .layer("api").definedBy("rego4k.server.shaking.api..")
            .layer("pages").definedBy("rego4k.server.shaking.pages..")
            .whereLayer("module").mayNotBeAccessedByAnyLayer()
            .whereLayer("api").mayOnlyBeAccessedByLayers("module")
            .whereLayer("pages").mayOnlyBeAccessedByLayers("module")
            .check(module)
    }
}
