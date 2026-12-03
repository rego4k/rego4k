package rego4k.bundles.signing

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import org.junit.jupiter.api.Test

class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.bundles.signing")

    /**
     * Signing uses these packages of rego4k:
     * - `rego4k`, `values` and `encodings`: the engine (for YAML), the values, and the JSON of tokens and structured files.
     * - `bundles`, `bundles.archives` and `bundles.errors`: the bundle, its raw files, and `BundleException`.
     * - `bundles.gojson`: `GoStruct`, to read `.signatures.json` and the JWT payload as OPA reads them into Go structs.
     * - `bundles.files`: `isRootFile`, to find `.signatures.json` at the root of the bundle, as OPA does.
     * - `signing`: the module `rego4k-signing-utils`, with the JWS, the signature algorithms, the PEM keys and the canonical JSON.
     * - `optins`: `Rego4kVolatile` marks the volatile parts of the module.
     */
    @Test
    fun `the module uses only these packages of rego4k`() {
        classes().that().resideInAPackage("rego4k.bundles.signing..")
            .should().onlyDependOnClassesThat(
                resideOutsideOfPackage("rego4k..").or(
                    resideInAnyPackage(
                        "rego4k.bundles.signing..", "rego4k", "rego4k.values..", "rego4k.encodings..",
                        "rego4k.bundles", "rego4k.bundles.archives..", "rego4k.bundles.errors..", "rego4k.bundles.gojson..", "rego4k.bundles.files..",
                        "rego4k.signing..", "rego4k.optins..",
                    ),
                ),
            )
            .check(module)
    }

    /**
     * The packages of the module are layers. From the bottom up, the layers are these:
     * - `files`: the digests of files and the `exclude_files` globs.
     * - `config`: the configs and the interfaces of the plugins.
     * - `jwt`: OPA's default signer and verifier.
     * - `signing`: `SignedBundle.read` and `Bundle.writeSigned`.
     */
    @Test
    fun `the packages of the module are layers`() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
            .layer("signing").definedBy("rego4k.bundles.signing")
            .layer("jwt").definedBy("rego4k.bundles.signing.jwt..")
            .layer("config").definedBy("rego4k.bundles.signing.config..")
            .layer("files").definedBy("rego4k.bundles.signing.files..")
            .whereLayer("signing").mayNotBeAccessedByAnyLayer()
            .whereLayer("jwt").mayOnlyAccessLayers("config", "files")
            .whereLayer("config").mayOnlyAccessLayers("files")
            .whereLayer("files").mayNotAccessAnyLayer()
            .check(module)
    }
}
