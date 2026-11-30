package rego4k.builtins

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import org.junit.jupiter.api.Test

/**
 * The standard library uses the API of core that a builtin of a user can use. It does not use the compiler or the evaluator.
 * - `builtin`, `error`, `value` and `encoding`: the builtin API, the errors, the values and JSON.
 * - `parse` and `ast`: `rego.parse_module` parses a module and gives its AST as a Value.
 */
class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.builtins")

    @Test
    fun `the module uses only these packages of core`() {
        classes().that().resideInAPackage("rego4k.builtins..")
            .should().onlyDependOnClassesThat(resideOutsideOfPackage("rego4k..").or(resideInAnyPackage("rego4k.builtins..", "rego4k.builtin..", "rego4k.error..", "rego4k.value..", "rego4k.encoding..", "rego4k.parse..", "rego4k.ast..")))
            .check(module)
    }
}
