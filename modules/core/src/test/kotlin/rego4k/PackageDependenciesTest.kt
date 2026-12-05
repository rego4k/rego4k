package rego4k

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File

/**
 * The packages of core are layers. From the bottom up, the layers are these:
 * - `optins`: `Rego4kVolatile`, the mark of a volatile declaration. Each layer can mark a volatile declaration.
 * - `values`: the Rego values.
 * - `trampolines`: `Trampoline`, which runs a deep recursion of suspend functions with a small stack.
 * - `encodings`: Values as JSON text.
 * - `ast`: the syntax tree. A literal in the tree holds a Value.
 * - `errors`: `RegoException`. It holds the location of the error in the source.
 * - `sources`: the lazy documents, which get their values from a `Source`.
 * - `types`: the types of values, as OPA's type checker sees them. The type of a builtin uses them.
 * - `budgets`: `Budget` and `BudgetMeter`, the limits of an evaluation. The meter throws a `RegoException`.
 * - `builtins`: the API that a builtin uses. Its context holds the meter of the budget.
 * - `parser`: the parser. It calls the `yaml.unmarshal` builtin to read a `# METADATA` block.
 * - `compiled`: the output of the compiler: `CompiledPolicy`, `CompiledQuery`, `CompiledRule` and `RuleNode`.
 *   A `CompiledPolicy` holds the types of its rules, for the type check of a query.
 * - `compiler`: the compiler. It does not call builtins, but it examines the calls of builtins with their types.
 * - `evaluator`: the evaluator. It evaluates the output of the compiler, not the compiler itself. It calls builtins.
 * - `partial`: the partial evaluator. It evaluates terms of the compiled rules in OPA's form, with the rewrites of the
 *   evaluator, and it uses the safety analysis of the compiler for the copy propagation.
 * - `caches`: `RegoCache`. It keeps each compiled policy with its rule indexes, which the evaluator builds.
 * - `rego4k`: `Rego`, the entry point. No other layer uses it.
 *
 * [uses] holds the direct dependencies. A layer can use each layer that it can reach through them, and no other layer.
 * Thus the packages have no cycles. The Mermaid diagram in `README.md` shows [uses], and a test keeps them the same.
 */
class PackageDependenciesTest {
    private val core = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k")

    private val packages = mapOf(
        "rego4k" to arrayOf("rego4k"),
        "caches" to arrayOf("rego4k.caches.."),
        "partial" to arrayOf("rego4k.partial.."),
        "evaluator" to arrayOf("rego4k.evaluator.."),
        "compiler" to arrayOf("rego4k.compiler", "rego4k.compiler.resolution..", "rego4k.compiler.safety..", "rego4k.compiler.checks..", "rego4k.compiler.typecheck..", "rego4k.compiler.stages.."),
        "compiled" to arrayOf("rego4k.compiler.compiled.."),
        "parser" to arrayOf("rego4k.parser.."),
        "builtins" to arrayOf("rego4k.builtins.."),
        "budgets" to arrayOf("rego4k.budgets.."),
        "sources" to arrayOf("rego4k.sources.."),
        "errors" to arrayOf("rego4k.errors.."),
        "types" to arrayOf("rego4k.types.."),
        "ast" to arrayOf("rego4k.ast.."),
        "encodings" to arrayOf("rego4k.encodings.."),
        "values" to arrayOf("rego4k.values.."),
        "trampolines" to arrayOf("rego4k.trampolines.."),
        "optins" to arrayOf("rego4k.optins.."),
    )

    private val uses = mapOf(
        "rego4k" to listOf("caches", "partial", "evaluator", "compiler", "parser", "sources"),
        "partial" to listOf("evaluator", "compiler"),
        "caches" to listOf("evaluator", "parser", "compiler"),
        "evaluator" to listOf("compiled", "builtins"),
        "compiler" to listOf("compiled", "errors", "types"),
        "compiled" to listOf("ast", "types"),
        "parser" to listOf("builtins", "encodings"),
        "builtins" to listOf("budgets", "types"),
        "budgets" to listOf("errors"),
        "types" to listOf("values"),
        "sources" to listOf("errors"),
        "errors" to listOf("ast"),
        "ast" to listOf("values", "trampolines"),
        "encodings" to listOf("values"),
        "values" to listOf("optins"),
        "trampolines" to listOf("optins"),
        "optins" to listOf(),
    )

    /** The layers that [layer] can reach through [uses]. */
    private fun reachable(layer: String): Set<String> = uses.getValue(layer).flatMap { reachable(it) + it }.toSet()

    @Test
    fun `the packages of core are layers`() {
        var rule = packages.entries.fold(layeredArchitecture().consideringOnlyDependenciesInLayers()) { r, (name, pkgs) ->
            r.layer(name).definedBy(*pkgs)
        }.whereLayer("rego4k").mayNotBeAccessedByAnyLayer()
        for (layer in uses.keys) {
            val allowed = reachable(layer)
            rule = if (allowed.isEmpty()) rule.whereLayer(layer).mayNotAccessAnyLayer()
            else rule.whereLayer(layer).mayOnlyAccessLayers(*allowed.toTypedArray())
        }
        rule.check(core)
    }

    @Test
    fun `the diagram in the README shows the direct dependencies`() {
        val arrows = Regex("""^ {4}(\w+) --> (\w+)$""", RegexOption.MULTILINE).findAll(File("README.md").readText())
            .map { it.groupValues[1] to it.groupValues[2] }.toSet()
        assertEquals(uses.flatMap { (from, to) -> to.map { from to it } }.toSet(), arrows)
    }
}
