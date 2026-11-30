package rego4k

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import org.junit.jupiter.api.Test
import rego4k.parser.grammar.parser

/**
 * The packages of core are layers. A layer uses only the layers that this test permits, so the packages have no cycles.
 * From the bottom up, the layers are these:
 * - `values`: the Rego values.
 * - `encodings`: Values as JSON text.
 * - `ast`: the syntax tree. A literal in the tree holds a Value.
 * - `errors`: `RegoException`. It holds the location of the error in the source.
 * - `builtins`: the API that a builtin uses.
 * - `parser`: the parser. It calls the `yaml.unmarshal` builtin to read a `# METADATA` block.
 * - `compiled`: the output of the compiler: `CompiledPolicy`, `CompiledQuery`, `CompiledRule` and `RuleNode`.
 * - `compiler`: the compiler. It does not call builtins.
 * - `evaluator`: the evaluator. It evaluates the output of the compiler, not the compiler itself. It calls builtins.
 * - `rego4k`: `Rego`, the entry point. No other layer uses it.
 */
class PackageDependenciesTest {
    private val core = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k")

    @Test
    fun `the packages of core are layers`() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
            .layer("rego4k").definedBy("rego4k")
            .layer("evaluator").definedBy("rego4k.evaluator..")
            .layer("compiler").definedBy("rego4k.compiler", "rego4k.compiler.resolution..", "rego4k.compiler.safety..")
            .layer("compiled").definedBy("rego4k.compiler.compiled..")
            .layer("parser").definedBy("rego4k.parser..")
            .layer("builtins").definedBy("rego4k.builtins..")
            .layer("errors").definedBy("rego4k.errors..")
            .layer("ast").definedBy("rego4k.ast..")
            .layer("encodings").definedBy("rego4k.encodings..")
            .layer("values").definedBy("rego4k.values..")
            .whereLayer("rego4k").mayNotBeAccessedByAnyLayer()
            .whereLayer("evaluator").mayOnlyAccessLayers("compiled", "builtins", "errors", "ast", "values")
            .whereLayer("compiler").mayOnlyAccessLayers("compiled", "errors", "ast", "values")
            .whereLayer("compiled").mayOnlyAccessLayers("ast", "values")
            .whereLayer("parser").mayOnlyAccessLayers("builtins", "errors", "ast", "encodings", "values")
            .whereLayer("builtins").mayOnlyAccessLayers("errors", "values")
            .whereLayer("errors").mayOnlyAccessLayers("ast")
            .whereLayer("ast").mayOnlyAccessLayers("values")
            .whereLayer("encodings").mayOnlyAccessLayers("values")
            .whereLayer("values").mayNotAccessAnyLayer()
            .check(core)
    }
}
