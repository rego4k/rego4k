package rego4k.debugger

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import org.junit.jupiter.api.Test

/**
 * The module uses only the public API of core:
 * - `Rego` compiles the modules and prepares the query. A tracer (`evaluator.tracers`) gets the steps of the evaluation.
 * - The events of the trace hold `values` and source locations (`ast.sources`). `encodings` reads and writes the JSON
 *   of the API. `errors` holds the errors of the parser, the compiler and the evaluator.
 * - The `main` function uses the builtins of `rego4k-builtins-stdlib-pure`, `rego4k-builtins-stdlib-provided`,
 *   `rego4k-builtins-stdlib-impure` and `rego4k-builtins-yaml`.
 *
 * Inside the module, the packages are layers, from the bottom up: `recordings` (the state of an evaluation from its
 * trace), `sessions` (the evaluation that pauses), `pages` (the files of the page), `server` (the API), and the
 * `main` function.
 */
class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.debugger")

    private fun layer(name: String, vararg uses: String) =
        classes().that().resideInAPackage("rego4k.debugger.$name..")
            .should().onlyDependOnClassesThat(
                resideOutsideOfPackage("rego4k.debugger..").or(resideInAnyPackage("rego4k.debugger.$name..", *uses.map { "rego4k.debugger.$it.." }.toTypedArray())),
            )
            .check(module)

    @Test
    fun `the module uses only these packages of core`() {
        classes().that().resideInAPackage("rego4k.debugger..")
            .should().onlyDependOnClassesThat(
                resideOutsideOfPackage("rego4k..").or(
                    resideInAnyPackage(
                        "rego4k", "rego4k.debugger..", "rego4k.evaluator.tracers", "rego4k.values..", "rego4k.ast.sources",
                        "rego4k.encodings..", "rego4k.errors..", "rego4k.builtins..", "rego4k.stdlib", "rego4k.provided", "rego4k.impure", "rego4k.yaml",
                    ),
                ),
            )
            .check(module)
    }

    @Test
    fun `the packages of the module are layers`() {
        layer("recordings")
        layer("sessions", "recordings")
        layer("pages")
        layer("server", "recordings", "sessions", "pages")
    }
}
