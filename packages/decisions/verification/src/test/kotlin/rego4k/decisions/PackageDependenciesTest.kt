package rego4k.decisions

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import org.junit.jupiter.api.Test

class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.decisions")

    /**
     * The packages of the module are layers. From the bottom up, the layers are these:
     * - `errors`: `DecisionException`. `bundles`: `BundleName`.
     * - `envelopes`, `statements`, `certificates` and `encodings`: the DSSE envelope, the in-toto Statement, the
     *   certificate chain of a key, and the JSON form of the provided values. They do not know decisions.
     * - `decisions`: the decision, the trust and the verifier.
     */
    @Test
    fun `the packages of the module are layers`() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
            .layer("decisions").definedBy("rego4k.decisions")
            .layer("envelopes").definedBy("rego4k.decisions.envelopes..")
            .layer("statements").definedBy("rego4k.decisions.statements..")
            .layer("certificates").definedBy("rego4k.decisions.certificates..")
            .layer("encodings").definedBy("rego4k.decisions.encodings..")
            .layer("errors").definedBy("rego4k.decisions.errors..")
            .layer("bundles").definedBy("rego4k.decisions.bundles..")
            .whereLayer("decisions").mayNotBeAccessedByAnyLayer()
            .whereLayer("envelopes").mayOnlyAccessLayers("errors")
            .whereLayer("statements").mayOnlyAccessLayers("errors")
            .whereLayer("certificates").mayOnlyAccessLayers("errors")
            .whereLayer("encodings").mayOnlyAccessLayers("errors")
            .whereLayer("errors").mayNotAccessAnyLayer()
            .whereLayer("bundles").mayNotAccessAnyLayer()
            .check(module)
    }
}
