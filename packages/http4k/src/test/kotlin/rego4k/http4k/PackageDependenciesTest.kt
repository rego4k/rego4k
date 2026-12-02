package rego4k.http4k

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import org.junit.jupiter.api.Test

/**
 * The module uses only the public API of core, and one package of the public API of stdlib:
 * - The conversion between http4k `Json` nodes and Values uses only the values and JSON. It uses `encodings` for two
 *   things that Go does: it replaces unpaired surrogates in strings, and it writes an object key that is not a string as JSON text.
 * - The `http.send` builtin also uses the API of builtins, their types, and the errors and locations of an evaluation.
 *   Its ports of Go (`rego4k.http4k.go`) use only the values and JSON.
 * - The `http.send` builtin uses `stdlib.http`, the request check that the `http.send` of `rego4k-builtins-stdlib-impure`
 *   also uses: the check of the method, Go's `url.Parse` of the URL, and the checks of the transport.
 */
class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.http4k")

    @Test
    fun `the module uses only these packages of rego4k`() {
        classes().that().resideInAPackage("rego4k.http4k..")
            .should().onlyDependOnClassesThat(
                resideOutsideOfPackage("rego4k..").or(
                    resideInAnyPackage("rego4k.http4k..", "rego4k.values..", "rego4k.encodings..", "rego4k.builtins..", "rego4k.types..", "rego4k.errors..", "rego4k.ast.sources..", "rego4k.stdlib.http.."),
                ),
            )
            .check(module)
    }

    @Test
    fun `the ports of Go use only the values and JSON`() {
        classes().that().resideInAPackage("rego4k.http4k.go..")
            .should().onlyDependOnClassesThat(resideOutsideOfPackage("rego4k..").or(resideInAnyPackage("rego4k.http4k.go..", "rego4k.values..", "rego4k.encodings..")))
            .check(module)
    }
}
