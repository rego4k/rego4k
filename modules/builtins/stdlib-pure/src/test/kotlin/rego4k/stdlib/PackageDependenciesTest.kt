package rego4k.stdlib

import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackage
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackages
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.library.Architectures.layeredArchitecture
import org.junit.jupiter.api.Test
import rego4k.builtins.Builtin

class PackageDependenciesTest {
    private val module = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("rego4k.stdlib", "rego4k.engines")

    /**
     * The standard library uses the API of core that a builtin of a user can use. It does not use the compiler or the evaluator.
     * - `builtins`, `types`, `errors`, `values` and `encodings`: the builtin API, the types of the builtins, the errors, the values and JSON.
     * - `budgets`: a builtin that can make a large value spends the steps of the budget of the query before it makes the value.
     * - `parser` and `ast`: `rego.parse_module` parses a module and gives its AST as a Value.
     * - `optins`: `Rego4kVolatile` marks the volatile parts of the module.
     */
    @Test
    fun `the module uses only these packages of core`() {
        classes().that().resideInAPackage("rego4k.stdlib..")
            .should().onlyDependOnClassesThat(resideOutsideOfPackage("rego4k..").or(resideInAnyPackage("rego4k.stdlib..", "rego4k.builtins..", "rego4k.budgets..", "rego4k.types..", "rego4k.errors..", "rego4k.values..", "rego4k.encodings..", "rego4k.parser..", "rego4k.ast..", "rego4k.optins..")))
            .check(module)
    }

    /**
     * `engines` composes an engine from the builtins: `Rego.standard(regex)` is a `Rego` with `Builtins.Pure.stdlib(regex)`. Thus it uses
     * `Rego` and `RegoCache` of core, and the builtins. No builtin uses it.
     */
    @Test
    fun `only engines uses the engine of core`() {
        classes().that().resideInAPackage("rego4k.engines..")
            .should().onlyDependOnClassesThat(resideOutsideOfPackage("rego4k..").or(resideInAnyPackage("rego4k", "rego4k.caches..", "rego4k.builtins..", "rego4k.stdlib", "rego4k.stdlib.regex")))
            .check(module)
        noClasses().that().resideInAPackage("rego4k.stdlib..").should().dependOnClassesThat().resideInAPackage("rego4k.engines..").check(module)
    }

    /**
     * The packages of the module are layers. From the bottom up, the layers are these:
     * - `codepoints`: the code points of a string.
     * - `go`: the ports of Go, for example `GoFloat` (`big.Float`) and `GoFmt` (`fmt.Sprintf`).
     * - `keys`: PEM, JWK, DER and signatures. The `tokens` and the `cryptography` builtins use them. `keys` reads a JWK
     *   with `go.fastjson.FastJson`, as jwx does.
     * - The categories: one package for each category of builtins in the OPA policy reference, for example `strings`.
     *   A category can use a different category. For example, `aggregates` uses `numbers` to add numbers.
     * - `stdlib`: `Builtins.Pure.stdlib(regex)`. It holds the builtins of all the categories. `clockBuiltins` holds the builtins of
     *   the categories that read the clock.
     */
    @Test
    fun `the packages of the module are layers`() {
        val helpers = arrayOf("rego4k.stdlib.codepoints..", "rego4k.stdlib.go..", "rego4k.stdlib.keys..")
        layeredArchitecture().consideringOnlyDependenciesInLayers()
            .layer("stdlib").definedBy("rego4k.stdlib")
            .layer("categories").definedBy(resideInAPackage("rego4k.stdlib.*..").and(resideOutsideOfPackages(*helpers)))
            .layer("keys").definedBy("rego4k.stdlib.keys..")
            .layer("go").definedBy("rego4k.stdlib.go..")
            .layer("codepoints").definedBy("rego4k.stdlib.codepoints..")
            .whereLayer("stdlib").mayNotBeAccessedByAnyLayer()
            .whereLayer("stdlib").mayOnlyAccessLayers("categories")
            .whereLayer("categories").mayOnlyAccessLayers("keys", "go", "codepoints")
            .whereLayer("keys").mayOnlyAccessLayers("go")
            .whereLayer("go").mayOnlyAccessLayers("codepoints")
            .whereLayer("codepoints").mayNotAccessAnyLayer()
            .check(module)
    }

    /**
     * The module holds only pure builtins, so a query that calls only `Builtins.Pure.stdlib(regex)` can be reproduced. A provided
     * builtin belongs in `rego4k-builtins-stdlib-provided`, and an impure builtin belongs in `rego4k-builtins-stdlib-impure`.
     */
    @Test
    fun `the module makes no provided or impure builtin`() {
        noClasses().should().dependOnClassesThat().belongToAnyOf(
            Builtin.Provided::class.java, Builtin.Provided.Companion::class.java, Builtin.Impure::class.java, Builtin.Impure.Companion::class.java,
        ).check(module)
    }
}
