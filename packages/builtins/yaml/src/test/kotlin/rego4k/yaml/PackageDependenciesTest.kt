package rego4k.yaml

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import org.junit.jupiter.api.Test

/**
 * The `yaml.*` builtins use only the builtin API, the types of builtins, the values and JSON.
 */
class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.yaml")

    @Test
    fun `the module uses only these packages of core`() {
        classes().that().resideInAPackage("rego4k.yaml..")
            .should().onlyDependOnClassesThat(resideOutsideOfPackage("rego4k..").or(resideInAnyPackage("rego4k.yaml..", "rego4k.builtins..", "rego4k.types..", "rego4k.values..", "rego4k.encodings..")))
            .check(module)
    }
}
