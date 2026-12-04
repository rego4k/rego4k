package rego4k.impure

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import org.junit.jupiter.api.Test
import rego4k.builtins.Builtin

class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.impure")

    /**
     * The impure builtins use only the API of core that a builtin of a user can use, and the public API of the standard library:
     * - `builtins`, `types`, `values` and `encodings` of core: the builtin API, the types of the builtins, the values and JSON.
     * - `stdlib`: `Stdlib`, which `Builtins.stdlib.impure` extends.
     * - `stdlib.http`: the check of the request object of `http.send`, which `providers.aws.sign_req` also uses.
     * - `stdlib.go.net`: Go's IP addresses, which the `net.*` builtins of the standard library also use.
     * - `stdlib.tokens`: the builtins that sign a token, with the random signatures.
     * - `optins` of core: `Rego4kVolatile` marks the volatile parts of the module.
     */
    @Test
    fun `the module uses only these packages of core and the standard library`() {
        classes().that().resideInAPackage("rego4k.impure..")
            .should().onlyDependOnClassesThat(resideOutsideOfPackage("rego4k..").or(resideInAnyPackage(
                "rego4k.impure..", "rego4k.builtins..", "rego4k.types..", "rego4k.values..", "rego4k.encodings..",
                "rego4k.stdlib", "rego4k.stdlib.http", "rego4k.stdlib.go.net", "rego4k.stdlib.tokens", "rego4k.optins..",
            )))
            .check(module)
    }

    /**
     * The module holds only impure builtins. A pure builtin belongs in `rego4k-builtins-stdlib-pure`, and a provided
     * builtin belongs in `rego4k-builtins-stdlib-provided`.
     */
    @Test
    fun `the module makes no pure or provided builtin`() {
        noClasses().should().dependOnClassesThat().belongToAnyOf(
            Builtin.Pure::class.java, Builtin.Pure.Companion::class.java, Builtin.Provided::class.java, Builtin.Provided.Companion::class.java,
        ).check(module)
    }
}
