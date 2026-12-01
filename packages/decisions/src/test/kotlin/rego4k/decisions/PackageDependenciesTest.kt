package rego4k.decisions

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import org.junit.jupiter.api.Test

class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.decisions")

    /**
     * The packages of the module are layers. From the bottom up, the layers are these:
     * - `errors`: `DecisionException`.
     * - `envelopes` and `statements`: the DSSE envelope, and the in-toto Statement. They do not know decisions.
     * - `decisions`: the decision, the signer and the verifier.
     */
    @Test
    fun `the packages of the module are layers`() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
            .layer("decisions").definedBy("rego4k.decisions")
            .layer("envelopes").definedBy("rego4k.decisions.envelopes..")
            .layer("statements").definedBy("rego4k.decisions.statements..")
            .layer("errors").definedBy("rego4k.decisions.errors..")
            .whereLayer("decisions").mayNotBeAccessedByAnyLayer()
            .whereLayer("envelopes").mayOnlyAccessLayers("errors")
            .whereLayer("statements").mayOnlyAccessLayers("errors")
            .whereLayer("errors").mayNotAccessAnyLayer()
            .check(module)
    }
}
