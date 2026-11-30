package rego4k.bundles.shaking

import rego4k.RegoFileName
import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.ast.terms.Call
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Var
import rego4k.bundles.packagePath
import rego4k.values.*
import rego4k.ast.traversals.terms

/**
 * `rego.metadata.chain()` gives the annotations of the rule that calls it, of its package, and of each package above it.
 * Package annotations can be in other modules: on a `package` declaration, or on a rule with `scope: package`
 * or `scope: subpackages`. If those modules have no reachable rule, tree shaking would lose the annotations.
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
 * If a kept rule calls `rego.metadata.chain()`, this function reaches each rule with a package annotation for its
 * package or a package above it. Then it calls itself again, because a rule that it reaches can call
 * `rego.metadata.chain()` too. It returns the modules whose `package` declaration has such an annotation.
 * Tree shaking keeps the `package` declaration of these modules.
 *
 * If no kept rule calls `rego.metadata.chain()`, the package annotations have no effect, and tree shaking does not keep them.
 */
internal fun Reachability.reachMetadataChains(modules: Map<RegoFileName, Module>): Set<RegoFileName> {
    val packageDeclarations = mutableSetOf<RegoFileName>()
    val done = mutableSetOf<List<String>>()
    while (true) {
        val kept = keptSpans()
        val chainPackages = modules.filter { (name, m) -> m.rules.any { it.span in kept[name].orEmpty() && it.callsMetadataChain() } }
            .values.map { it.packagePath() }.filter { it !in done }.toSet()
        if (chainPackages.isEmpty()) return packageDeclarations
        done += chainPackages
        for ((name, module) in modules) {
            val pkg = module.packagePath()
            for (chainPackage in chainPackages.filter { it.startsWith(pkg) }) {
                val applies = { annotations: Value? -> scopeOf(annotations) == "subpackages" || (scopeOf(annotations) == "package" && chainPackage == pkg) }
                if (applies(module.annotations)) packageDeclarations += name
                module.rules.filter { applies(it.annotations) }.forEach { reach(pkg + it.groundPath()) }
            }
        }
    }
}

private fun Rule.callsMetadataChain() = terms().any { it is Call && it.opName == "rego.metadata.chain" }

private fun scopeOf(annotations: Value?) = ((annotations as? Obj)?.get("scope") as? Str)?.value

/** The leading names of the head of the rule: `p.q[x]` gives `["p", "q"]`. */
private fun Rule.groundPath(): List<String> =
    listOf((head.ref.head as Var).name) + head.ref.path.takeWhile { (it as? Scalar)?.value is Str }.map { ((it as Scalar).value as Str).value }

private fun List<String>.startsWith(prefix: List<String>) = size >= prefix.size && subList(0, prefix.size) == prefix
