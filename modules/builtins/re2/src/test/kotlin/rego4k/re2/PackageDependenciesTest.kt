package rego4k.re2

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import org.junit.jupiter.api.Test

/**
 * The RE2 engine uses only these packages:
 * - `builtins` of core: `BuiltinException`.
 * - `stdlib.regex` of the standard library: the API of a regex engine.
 *   The module does not use the other packages of the standard library.
 * - `optins` of core: `Rego4kVolatile` marks the volatile parts of the module.
 */
class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.re2")

    @Test
    fun `the module uses only these packages of core and the standard library`() {
        classes().that().resideInAPackage("rego4k.re2..")
            .should().onlyDependOnClassesThat(
                resideOutsideOfPackage("rego4k..").or(resideInAnyPackage("rego4k.re2..", "rego4k.builtins..", "rego4k.stdlib.regex", "rego4k.optins.."))
            )
            .check(module)
    }
}
