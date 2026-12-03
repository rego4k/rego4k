package rego4k.bundles

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import org.junit.jupiter.api.Test

class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.bundles")

    /**
     * Bundles use these packages of core:
     * - `rego4k`: the engine. A YAML data file needs the `yaml.unmarshal` builtin of the engine.
 * - `parser.grammar`: the `Parser` of the engine parses the modules of a bundle.
     * - `values` and `encodings`: the data documents, and the JSON files.
     * - `ast` and `compiler.compiled`: tree shaking reads the spans and the imports of the parsed modules,
     *   and the resolved refs in the rule tree of the compiled policy.
     * - `errors`: tree shaking compiles its result, and reports a `RegoException` as a `BundleException`.
     * - `builtins`: tree shaking lists the builtins that its result needs, with the builtins that each of them calls.
     * - `optins`: `Rego4kVolatile` marks the volatile parts of the module.
     */
    @Test
    fun `the module uses only these packages of core`() {
        classes().that().resideInAPackage("rego4k.bundles..")
            .should().onlyDependOnClassesThat(
                resideOutsideOfPackage("rego4k..").or(
                    resideInAnyPackage("rego4k.bundles..", "rego4k", "rego4k.parser.grammar", "rego4k.values..", "rego4k.encodings..", "rego4k.ast..", "rego4k.compiler.compiled..", "rego4k.errors..", "rego4k.builtins..", "rego4k.optins.."),
                ),
            )
            .check(module)
    }

    /**
     * The packages of the module are layers. From the bottom up, the layers are these:
     * - `errors`: `BundleException`.
     * - `archives`: the `.tar.gz` format.
     * - `gojson`: `GoStruct`, a JSON object as Go reads it into a struct. OPA reads the manifest and the signatures in this way.
     * - `files`: the kinds of file in a bundle: `DataFileName`, `DataFile`, `Manifest` and `WasmModule`.
     * - `bundles`: `Bundle`. It reads and writes the files of a bundle.
     * - `shaking`: tree shaking. It makes a smaller `Bundle` from a `Bundle`.
     * - `hashing`: the hash of the contents of a `Bundle`.
     */
    @Test
    fun `the packages of the module are layers`() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
            .layer("shaking").definedBy("rego4k.bundles.shaking..")
            .layer("hashing").definedBy("rego4k.bundles.hashing..")
            .layer("bundles").definedBy("rego4k.bundles")
            .layer("files").definedBy("rego4k.bundles.files..")
            .layer("archives").definedBy("rego4k.bundles.archives..")
            .layer("gojson").definedBy("rego4k.bundles.gojson..")
            .layer("errors").definedBy("rego4k.bundles.errors..")
            .whereLayer("shaking").mayNotBeAccessedByAnyLayer()
            .whereLayer("shaking").mayOnlyAccessLayers("bundles", "files", "errors")
            .whereLayer("hashing").mayNotBeAccessedByAnyLayer()
            .whereLayer("hashing").mayOnlyAccessLayers("bundles", "files")
            .whereLayer("bundles").mayOnlyAccessLayers("files", "archives", "errors")
            .whereLayer("files").mayOnlyAccessLayers("gojson", "errors")
            .whereLayer("gojson").mayOnlyAccessLayers("errors")
            .whereLayer("archives").mayOnlyAccessLayers("errors")
            .whereLayer("errors").mayNotAccessAnyLayer()
            .check(module)
    }
}
