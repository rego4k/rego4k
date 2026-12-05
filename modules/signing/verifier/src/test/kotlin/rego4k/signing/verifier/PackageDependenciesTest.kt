package rego4k.signing.verifier

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackages
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import org.junit.jupiter.api.Test

class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.signing.verifier")

    /**
     * A system that receives decisions only verifies them. Thus the verifier uses only `rego4k-signing-utils`, the values
     * and the JSON text of core, the provided values of a query, the reads of a lazy input (`rego4k.sources.reads`), and
     * the record of the calls of impure builtins (`rego4k.builtins.calls`).
     * It does not use the engine, bundles or http4k.
     */
    @Test
    fun `the verifier uses no engine, no bundles and no http4k`() {
        classes().that().resideInAPackage("rego4k.signing.verifier..")
            .should().onlyDependOnClassesThat(
                resideOutsideOfPackages("rego4k..", "org.http4k..").or(
                    resideInAnyPackage("rego4k.signing..", "rego4k.values..", "rego4k.encodings..", "rego4k.builtins.contexts..", "rego4k.sources.reads..", "rego4k.builtins.calls.."),
                ),
            )
            .check(module)
    }

    /**
     * The packages of the module are layers. From the bottom up, the layers are these:
     * - `errors`: `DecisionException`. `bundles`: `BundleName`.
     * - `envelopes`, `certificates` and `encodings`: the DSSE envelope, the certificate chain of a key, and the JSON
     *   form of the provided values. They do not know decisions.
     * - `statements`: the in-toto Statement, in the payload of an envelope.
     * - `decisions`: the decision, the signed input (`inputs`), the included values (`inclusions`), the reads of a lazy
     *   input (`reads`), the trust and the verifier. A decision holds a signed input and included values, and they use the trust and the digest of the
     *   decision. Thus they are one layer.
     */
    @Test
    fun `the packages of the module are layers`() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
            .layer("decisions").definedBy("rego4k.signing.verifier", "rego4k.signing.verifier.inputs..", "rego4k.signing.verifier.inclusions..", "rego4k.signing.verifier.reads..")
            .layer("envelopes").definedBy("rego4k.signing.verifier.envelopes..")
            .layer("statements").definedBy("rego4k.signing.verifier.statements..")
            .layer("certificates").definedBy("rego4k.signing.verifier.certificates..")
            .layer("encodings").definedBy("rego4k.signing.verifier.encodings..")
            .layer("errors").definedBy("rego4k.signing.verifier.errors..")
            .layer("bundles").definedBy("rego4k.signing.verifier.bundles..")
            .whereLayer("decisions").mayNotBeAccessedByAnyLayer()
            .whereLayer("envelopes").mayOnlyAccessLayers("errors")
            .whereLayer("statements").mayOnlyAccessLayers("envelopes", "errors")
            .whereLayer("certificates").mayOnlyAccessLayers("errors")
            .whereLayer("encodings").mayOnlyAccessLayers("errors")
            .whereLayer("errors").mayNotAccessAnyLayer()
            .whereLayer("bundles").mayNotAccessAnyLayer()
            .check(module)
    }
}
