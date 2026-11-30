package rego4k.bundles

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import org.junit.jupiter.api.Test

/**
 * Bundles use these packages of core:
 * - `rego4k`: the engine. A YAML data file needs the `yaml.unmarshal` builtin of the engine.
 * - `value` and `encoding`: the data documents, and the JSON files.
 */
class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.bundles")

    @Test
    fun `the module uses only these packages of core`() {
        classes().that().resideInAPackage("rego4k.bundles..")
            .should().onlyDependOnClassesThat(
                resideOutsideOfPackage("rego4k..").or(resideInAnyPackage("rego4k.bundles..", "rego4k", "rego4k.value..", "rego4k.encoding..")),
            )
            .check(module)
    }
}
