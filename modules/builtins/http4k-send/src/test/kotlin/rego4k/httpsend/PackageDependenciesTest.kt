package rego4k.httpsend

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import org.junit.jupiter.api.Test

/**
 * The module uses only the public API of core, and two packages of the public API of stdlib:
 * - The `http.send` builtin uses the values, JSON, the API of builtins, their types, and the errors and locations of an
 *   evaluation.
 *   Its ports of Go (`rego4k.httpsend.go`) use only the values and JSON.
 * - The `http.send` builtin uses `stdlib.http`, the request check that the `http.send` of `rego4k-builtins-stdlib-impure`
 *   also uses: the check of the method, Go's `url.Parse` of the URL, and the checks of the transport.
 * - The `http.send` builtin uses `stdlib.go`, the ports of Go of stdlib: `fmt`, `strconv` and `time.ParseDuration`.
 *   The module has no copy of them.
 * - Each package uses `optins` of core: `Rego4kVolatile` marks the volatile parts of the module.
 */
class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.httpsend")

    @Test
    fun `the module uses only these packages of rego4k`() {
        classes().that().resideInAPackage("rego4k.httpsend..")
            .should().onlyDependOnClassesThat(
                resideOutsideOfPackage("rego4k..").or(
                    resideInAnyPackage("rego4k.httpsend..", "rego4k.values..", "rego4k.encodings..", "rego4k.builtins..", "rego4k.types..", "rego4k.errors..", "rego4k.ast.sources..", "rego4k.stdlib.http..", "rego4k.stdlib.go..", "rego4k.optins.."),
                ),
            )
            .check(module)
    }

    @Test
    fun `the ports of Go use only the values and JSON`() {
        classes().that().resideInAPackage("rego4k.httpsend.go..")
            .should().onlyDependOnClassesThat(resideOutsideOfPackage("rego4k..").or(resideInAnyPackage("rego4k.httpsend.go..", "rego4k.values..", "rego4k.encodings..", "rego4k.optins..")))
            .check(module)
    }
}
