package rego4k

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import org.junit.jupiter.api.Test

/**
 * The packages of core are layers. A layer uses only the layers that this test permits, so the packages have no cycles.
 * From the bottom up, the layers are these:
 * - `values`: the Rego values.
 * - `encoding`: Values as JSON text.
 * - `ast`: the syntax tree. A literal in the tree holds a Value.
 * - `error`: `RegoException`. It holds the location of the error in the source.
 * - `builtin`: the API that a builtin uses.
 * - `parse`: the parser. It calls the `yaml.unmarshal` builtin to read a `# METADATA` block.
 * - `compile`: the compiler. It does not call builtins.
 * - `eval`: the evaluator. It calls builtins.
 * - `rego4k`: `Rego`, the entry point. No other layer uses it.
 */
class PackageDependenciesTest {
    private val core = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k")

    @Test
    fun `the packages of core are layers`() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
            .layer("rego4k").definedBy("rego4k")
            .layer("eval").definedBy("rego4k.eval..")
            .layer("compile").definedBy("rego4k.compile..")
            .layer("parse").definedBy("rego4k.parse..")
            .layer("builtin").definedBy("rego4k.builtin..")
            .layer("error").definedBy("rego4k.error..")
            .layer("ast").definedBy("rego4k.ast..")
            .layer("encoding").definedBy("rego4k.encoding..")
            .layer("values").definedBy("rego4k.values..")
            .whereLayer("rego4k").mayNotBeAccessedByAnyLayer()
            .whereLayer("eval").mayOnlyAccessLayers("compile", "builtin", "error", "ast", "values")
            .whereLayer("compile").mayOnlyAccessLayers("error", "ast", "values")
            .whereLayer("parse").mayOnlyAccessLayers("builtin", "error", "ast", "encoding", "values")
            .whereLayer("builtin").mayOnlyAccessLayers("error", "values")
            .whereLayer("error").mayOnlyAccessLayers("ast")
            .whereLayer("ast").mayOnlyAccessLayers("values")
            .whereLayer("encoding").mayOnlyAccessLayers("values")
            .whereLayer("values").mayNotAccessAnyLayer()
            .check(core)
    }
}
