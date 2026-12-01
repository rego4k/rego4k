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
     */
    @Test
    fun `the module uses only these packages of rego4k`() {
        classes().that().resideInAPackage("rego4k.bundles.signing..")
            .should().onlyDependOnClassesThat(
                resideOutsideOfPackage("rego4k..").or(
                    resideInAnyPackage(
                        "rego4k.bundles.signing..", "rego4k", "rego4k.values..", "rego4k.encodings..",
                        "rego4k.bundles", "rego4k.bundles.archives..", "rego4k.bundles.errors..", "rego4k.bundles.gojson..", "rego4k.bundles.files..",
                    ),
                ),
            )
            .check(module)
    }

    /**
     * The packages of the module are layers. From the bottom up, the layers are these:
     * - `files` and `keys`: the digests of files and the `exclude_files` globs, and the PEM keys.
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
            .layer("keys").definedBy("rego4k.bundles.signing.keys..")
            .whereLayer("signing").mayNotBeAccessedByAnyLayer()
            .whereLayer("jwt").mayOnlyAccessLayers("config", "files", "keys")
            .whereLayer("config").mayOnlyAccessLayers("files")
            .whereLayer("files").mayNotAccessAnyLayer()
            .whereLayer("keys").mayNotAccessAnyLayer()
            .check(module)
    }
}
