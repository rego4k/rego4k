package rego4k.bundles.shaking

import rego4k.RegoFileName
import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.ast.sources.Span
import rego4k.ast.terms.Call
import rego4k.ast.traversals.terms
import rego4k.bundles.packagePath

/**
 * `rego.metadata.chain()` gives the annotations of the rule that calls it, of its package, and of each package above it.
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
internal fun chainPackageDeclarations(modules: Map<RegoFileName, Module>, kept: Map<RegoFileName, Set<Span>>): Set<RegoFileName> {
    val chainPackages = modules.filter { (name, m) -> m.rules.any { it.span in kept[name].orEmpty() && it.callsMetadataChain() } }
        .values.map { it.packagePath() }.toSet()
    return modules.filterValues { module ->
        val pkg = module.packagePath()
        module.annotations.any {
            when (it.scope) {
                "package" -> pkg in chainPackages
                "subpackages" -> chainPackages.any { chain -> chain.startsWith(pkg) }
                else -> false
            }
        }
    }.keys
}

private fun Rule.callsMetadataChain() = terms().any { it is Call && it.opName == "rego.metadata.chain" }

private fun List<String>.startsWith(prefix: List<String>) = size >= prefix.size && subList(0, prefix.size) == prefix
