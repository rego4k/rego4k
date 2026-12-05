package rego4k.debugger

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import org.junit.jupiter.api.Test

/**
 * The module uses only the public API of core:
 * - `Rego` compiles the modules with a `RegoCache` (`caches`), and evaluates the query to a `QueryResult` (`evaluator`).
 *   A tracer (`evaluator.tracers`) gets the steps of the evaluation. `builtins.contexts` gives the impure calls.
 * - `parser.grammar` gives the tokens of Rego (`RegoTokens`) and parses a query, for the colours of the editors. It also
 *   parses the test rules of a module, for their example inputs (`ast` and `ast.terms`).
 * - The events of the trace hold `values` and source locations (`ast.sources`). `encodings` reads and writes the JSON
 *   of the signals. `errors` holds the errors of the parser, the compiler and the evaluator.
 * - The `main` function uses `Builtins.stdlib(Re2Engine)` of `rego4k-builtins-stdlib` and `rego4k-builtins-re2`.
 * - `optins`: `Rego4kVolatile` marks the volatile parts of the module.
 * - The tools use `rego4k-testing-core` (`testing`), the test runner of `opa test`, and OPA's AST JSON
 *   (`ast.encodings` and `encodings`) of `opa parse`, the formatter of `opa fmt` (`formatter`),
 *   and the explanations (`evaluator.tracers.explanations`) and the partial evaluation (`partial`) of `opa eval`.
 * - The styles take the design tokens of `rego4k-server-core` (`server.styles`).
 * - `sources` and `sources.reads` give the parts of the input and the data that the whole query reads, from an
 *   evaluation with a lazy input.
 *
 * Inside the module, the packages are layers, from the bottom up: `recordings` (the state of an evaluation from its
 * trace), `replays` (the replay of a query to a step), `signals` (the state of the page), `catalogs` (the bundles of
 * the application) and `inputs` (the example inputs of the files), `models` (the typed models of
 * the parts of the page), `tools` (the tools on the files of the page), `colours` (the tokens and the errors of the editors), `components` (the HTML of the parts),
 * `scripts` (the Datastar client and the web components that the page loads),
 * `pages` (the page from the signals and a replay),
 * `server` (the actions), and the `main` function.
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
                        "rego4k", "rego4k.debugger..", "rego4k.ast", "rego4k.ast.terms", "rego4k.ast.encodings", "rego4k.evaluator", "rego4k.evaluator.tracers", "rego4k.evaluator.tracers.explanations", "rego4k.partial", "rego4k.values..", "rego4k.ast.sources", "rego4k.caches", "rego4k.parser.grammar",
                        "rego4k.encodings..", "rego4k.errors..", "rego4k.builtins..", "rego4k.stdlib", "rego4k.full", "rego4k.re2", "rego4k.optins",
                        "rego4k.testing", "rego4k.formatter", "rego4k.server.styles", "rego4k.sources", "rego4k.sources.reads",
                    ),
                ),
            )
            .check(module)
    }

    @Test
    fun `the packages of the module are layers`() {
        layer("recordings")
        layer("replays", "recordings")
        layer("signals", "replays")
        layer("catalogs", "signals", "replays")
        layer("inputs", "signals", "replays")
        layer("models", "replays")
        layer("colours", "models")
        layer("tools", "signals", "replays", "models")
        layer("components", "models")
        layer("scripts", "components", "models")
        layer("pages", "recordings", "replays", "signals", "catalogs", "inputs", "models", "tools", "colours", "components", "scripts")
        layer("server", "recordings", "replays", "signals", "catalogs", "inputs", "models", "tools", "colours", "components", "scripts", "pages")
    }
}
