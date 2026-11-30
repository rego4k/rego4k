package rego4k.stdlib

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import org.junit.jupiter.api.Test

/**
 * The standard library uses the API of core that a builtin of a user can use. It does not use the compiler or the evaluator.
 * - `builtins`, `errors`, `values` and `encodings`: the builtin API, the errors, the values and JSON.
 * - `parsing` and `ast`: `rego.parse_module` parses a module and gives its AST as a Value.
 */
class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.stdlib")

    @Test
    fun `the module uses only these packages of core`() {
        classes().that().resideInAPackage("rego4k.stdlib..")
            .should().onlyDependOnClassesThat(resideOutsideOfPackage("rego4k..").or(resideInAnyPackage("rego4k.stdlib..", "rego4k.builtins..", "rego4k.errors..", "rego4k.values..", "rego4k.encodings..", "rego4k.parsing..", "rego4k.ast..")))
            .check(module)
    }
}
