package rego4k.provided

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import org.junit.jupiter.api.Test
import rego4k.builtins.Builtin

class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.provided")

    /**
     * The provided builtins use only the API of core that a builtin of a user can use, and the public API of the standard library:
     * - `builtins`, `types` and `values` of core: the builtin API, the types of the builtins and the values.
     * - `stdlib` and `stdlib.time`: `Stdlib`, which `Builtins.stdlib.provided` extends, and the builtins that read the clock
     *   (`clockBuiltins`), with the clock that this module gives.
     * - `stdlib.go.zoneinfo`: the interface of the zones that this module gives.
     * - `optins` of core: `Rego4kVolatile` marks the volatile parts of the module.
     */
    @Test
    fun `the module uses only these packages of core and the standard library`() {
        classes().that().resideInAPackage("rego4k.provided..")
            .should().onlyDependOnClassesThat(resideOutsideOfPackage("rego4k..").or(resideInAnyPackage(
                "rego4k.provided..", "rego4k.builtins..", "rego4k.types..", "rego4k.values..",
                "rego4k.stdlib", "rego4k.stdlib.time", "rego4k.stdlib.go.zoneinfo", "rego4k.optins..",
            )))
            .check(module)
    }

    /**
     * The module holds only provided builtins. A pure builtin belongs in `rego4k-builtins-stdlib-pure`, and an impure
     * builtin belongs in `rego4k-builtins-stdlib-impure`.
     */
    @Test
    fun `the module makes no pure or impure builtin`() {
        noClasses().should().dependOnClassesThat().belongToAnyOf(
            Builtin.Pure::class.java, Builtin.Pure.Companion::class.java, Builtin.Impure::class.java, Builtin.Impure.Companion::class.java,
        ).check(module)
    }
}
