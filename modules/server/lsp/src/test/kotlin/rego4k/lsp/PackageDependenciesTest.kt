package rego4k.lsp

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import org.junit.jupiter.api.Test

/**
 * The module uses only the public API of core:
 * - `Rego` parses (with its `Parser`) and compiles the modules. The errors of the parser and the compiler give the diagnostics.
 * - The resolution of names reads the AST and its source locations, and the builtins and their types for the hovers.
 * - `rego4k` is the package of `Rego`, and `values` holds the strings of the AST and of the `# METADATA` blocks.
 * - `formats` uses the formatter of `rego4k-formatter`.
 * - The default builtins of `RegoLanguageServer` are the pure builtins with `Re2Engine` (`rego4k-builtins-re2`), and
 *   the provided and impure builtins. The `main` function uses `Builtins.stdlib.all(Re2Engine)` of `rego4k-builtins-stdlib`.
 * - `optins`: `Rego4kVolatile` marks the volatile parts of the module.
 *
 * Inside the module, the packages are layers, from the bottom up: `workspaces` (the files and their parses), `resolution`
 * (the names of one module), `indexes` (the names of the workspace), `keywords`, `diagnostics`, `hovers` and `outlines`,
 * `completions` (with the signatures of the hovers) and `renames`, and the server.
 */
class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.lsp")

    private fun layer(name: String, vararg uses: String) =
        classes().that().resideInAPackage("rego4k.lsp.$name..")
            .should().onlyDependOnClassesThat(resideOutsideOfPackage("rego4k.lsp..").or(resideInAnyPackage("rego4k.lsp.$name..", *uses.map { "rego4k.lsp.$it.." }.toTypedArray())))
            .check(module)

    @Test
    fun `the module uses only these packages of core`() {
        classes().that().resideInAPackage("rego4k.lsp..")
            .should().onlyDependOnClassesThat(
                resideOutsideOfPackage("rego4k..").or(
                    resideInAnyPackage("rego4k", "rego4k.parser.grammar", "rego4k.lsp..", "rego4k.ast..", "rego4k.builtins..", "rego4k.errors..", "rego4k.values..", "rego4k.types..", "rego4k.formatter", "rego4k.stdlib", "rego4k.provided", "rego4k.impure", "rego4k.full", "rego4k.re2", "rego4k.optins"),
                ),
            )
            .check(module)
    }

    @Test
    fun `the packages of the module are layers`() {
        layer("workspaces")
        layer("resolution", "workspaces")
        layer("indexes", "resolution", "workspaces")
        layer("diagnostics", "workspaces")
        layer("hovers", "indexes", "resolution", "workspaces")
        layer("outlines", "resolution", "workspaces")
        layer("formats", "workspaces")
        layer("keywords")
        layer("completions", "hovers", "indexes", "keywords", "resolution", "workspaces")
        layer("renames", "indexes", "keywords", "resolution", "workspaces")
    }
}
