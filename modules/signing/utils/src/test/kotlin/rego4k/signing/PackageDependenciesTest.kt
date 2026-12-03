package rego4k.signing

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import org.junit.jupiter.api.Test

class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.signing")

    /**
     * The module uses only the values and the JSON text of core. It does not use the engine or bundles. `Rego4kVolatile`
     * (`optins`) marks the volatile parts of the module.
     */
    @Test
    fun `the module uses only the values and the encodings of core`() {
        classes().that().resideInAPackage("rego4k.signing..")
            .should().onlyDependOnClassesThat(
                resideOutsideOfPackage("rego4k..").or(resideInAnyPackage("rego4k.signing..", "rego4k.values..", "rego4k.encodings..", "rego4k.optins..")),
            )
            .check(module)
    }

    /**
     * The packages of the module are layers. From the bottom up, the layers are these:
     * - `errors`: `SigningException`.
     * - `keys` and `encodings`: the PEM keys, and the canonical JSON.
     * - `algorithms` and `jws`: the signature algorithms, and the JWS in compact form. The JWS gets its signature from a
     *   function, so it does not use the algorithms.
     */
    @Test
    fun `the packages of the module are layers`() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
            .layer("jws").definedBy("rego4k.signing.jws..")
            .layer("algorithms").definedBy("rego4k.signing.algorithms..")
            .layer("keys").definedBy("rego4k.signing.keys..")
            .layer("encodings").definedBy("rego4k.signing.encodings..")
            .layer("errors").definedBy("rego4k.signing.errors..")
            .whereLayer("jws").mayNotBeAccessedByAnyLayer()
            .whereLayer("jws").mayOnlyAccessLayers("errors")
            .whereLayer("algorithms").mayNotBeAccessedByAnyLayer()
            .whereLayer("algorithms").mayOnlyAccessLayers("keys", "errors")
            .whereLayer("keys").mayOnlyAccessLayers("errors")
            .whereLayer("encodings").mayNotAccessAnyLayer()
            .whereLayer("errors").mayNotAccessAnyLayer()
            .check(module)
    }
}
