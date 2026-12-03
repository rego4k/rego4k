package rego4k.bundles.shaking.modules

import rego4k.RegoFileName
import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.ast.sources.Span
import rego4k.ast.terms.Call
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Var
import rego4k.ast.traversals.terms
import rego4k.bundles.packagePath
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/**
 * `rego.metadata.chain()` gives the annotations of the rule that calls it, of its package, and of each package above it.
 * As in OPA, it also gives the `subpackages` annotation of the package at the path of the rule.
 * A package annotation is on a `package` declaration, with `scope: package` or `scope: subpackages`. It can be
 * in a module that has no reachable rule. Then tree shaking must keep the `package` declaration of that module.
 *
 * ```rego
 * # authz/meta.rego                     # No rule here is reachable, but the chain of authz.rules includes this annotation.
 * # METADATA
 * # title: Authorization
 * # scope: subpackages
 * package authz
 *
 * # authz/rules/policy.rego
 * package authz.rules
 *
 * allow if "Authorization" in {a.annotations.title | some a in rego.metadata.chain()}
 * ```
 *
 * This function returns the modules whose `package` declaration has an annotation in the chain of a [kept] rule
 * that calls `rego.metadata.chain()`. [kept] has the spans of the kept rules, by module.
 * If no kept rule calls `rego.metadata.chain()`, the package annotations have no effect, and the result is empty.
 */
@Rego4kVolatile fun chainPackageDeclarations(modules: Map<RegoFileName, Module>, kept: Map<RegoFileName, Set<Span>>): Set<RegoFileName> {
    val chainRules = modules.flatMap { (name, m) -> m.rules.filter { it.span in kept[name].orEmpty() && it.callsMetadataChain() }.map { m to it } }
    val chainPackages = chainRules.map { (m, _) -> m.packagePath() }.toSet()
    val chainRulePaths = chainRules.map { (m, rule) -> m.packagePath() + rule.groundPath() }.toSet()
    return modules.filterValues { module ->
        val pkg = module.packagePath()
        module.annotations.any {
            when (it.scope) {
                "package" -> pkg in chainPackages
                "subpackages" -> pkg in chainRulePaths || chainPackages.any { chain -> chain.startsWith(pkg) }
                else -> false
            }
        }
    }.keys
}

private fun Rule.callsMetadataChain() = terms().any { it is Call && it.opName == "rego.metadata.chain" }

/** The path of the rule in its package, up to the first key that is not a string: `a.b[x]` gives `["a", "b"]`. */
@Rego4kVolatile fun Rule.groundPath(): List<String> =
    listOf((head.ref.head as Var).name) + head.ref.path.map { ((it as? Scalar)?.value as? Str)?.value }.takeWhile { it != null }.requireNoNulls()

private fun List<String>.startsWith(prefix: List<String>) = size >= prefix.size && subList(0, prefix.size) == prefix
