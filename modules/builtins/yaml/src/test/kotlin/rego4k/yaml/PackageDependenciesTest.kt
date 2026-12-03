package rego4k.yaml

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import org.junit.jupiter.api.Test

class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.yaml")

    /**
     * The `yaml.*` builtins use only the builtin API, the types of builtins, the values and JSON. `Rego4kVolatile` (`optins`)
     * marks the volatile parts of the module.
     */
    @Test
    fun `the module uses only these packages of core`() {
        classes().that().resideInAPackage("rego4k.yaml..")
            .should().onlyDependOnClassesThat(resideOutsideOfPackage("rego4k..").or(resideInAnyPackage("rego4k.yaml..", "rego4k.builtins..", "rego4k.types..", "rego4k.values..", "rego4k.encodings..", "rego4k.optins..")))
            .check(module)
    }

    /**
     * The packages of the module are layers, as in go-yaml and OPA. From the bottom up, the layers are these:
     * - `golang`: the Go values that go-yaml decodes, and Go's text of floats and values.
     * - `scalars`: the tag and the value of a scalar (go-yaml's `resolve`).
     * - `nodes`: the node tree of a YAML document (go-yaml's parser). snakeyaml reads the text.
     * - `decoding`: a node tree to Go values (go-yaml's decoder), and Go values to a `Value` through JSON (OPA).
     * - `encoding`: a `Value` to YAML text (OPA and go-yaml's encoder).
     * - `yaml`: the builtins.
     */
    @Test
    fun `the packages of the module are layers`() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
            .layer("yaml").definedBy("rego4k.yaml")
            .layer("encoding").definedBy("rego4k.yaml.encoding..")
            .layer("decoding").definedBy("rego4k.yaml.decoding..")
            .layer("nodes").definedBy("rego4k.yaml.nodes..")
            .layer("scalars").definedBy("rego4k.yaml.scalars..")
            .layer("golang").definedBy("rego4k.yaml.golang..")
            .whereLayer("yaml").mayNotBeAccessedByAnyLayer()
            .whereLayer("encoding").mayOnlyBeAccessedByLayers("yaml")
            .whereLayer("encoding").mayOnlyAccessLayers("scalars", "golang")
            .whereLayer("decoding").mayOnlyBeAccessedByLayers("yaml")
            .whereLayer("decoding").mayOnlyAccessLayers("nodes", "scalars", "golang")
            .whereLayer("nodes").mayOnlyAccessLayers("scalars")
            .whereLayer("scalars").mayOnlyAccessLayers("golang")
            .whereLayer("golang").mayNotAccessAnyLayer()
            .check(module)
    }
}
