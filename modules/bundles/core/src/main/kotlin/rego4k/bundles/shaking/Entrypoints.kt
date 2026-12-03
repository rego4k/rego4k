package rego4k.bundles.shaking

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.compiler.compiled.RuleNode

/**
 * The entrypoints that [shake] accepts for the rules of this bundle, in the form of `opa build -e`: the path of each
 * package and of each rule, in the order of the paths. For example, `package authz` with the rule `allow` gives
 * `authz` and `authz/allow`. A rule with a variable in its ref, for example `limits[name] := 1`, is at the constant
 * part of its ref: `authz/limits`. [rego] compiles the modules.
 *
 * [shake] also accepts a path of the data files, and a path below a rule. This list does not have them.
 */
fun Bundle.entrypoints(rego: Rego): List<String> = paths(compile(rego).compiled.root, emptyList()).map { it.joinToString("/") }.sorted()

private fun paths(node: RuleNode, path: List<String>): List<List<String>> =
    listOfNotNull(path.takeIf { it.isNotEmpty() && (node.isPackage || node.rules.isNotEmpty()) }) +
        node.children.flatMap { (name, child) -> paths(child, path + name) }
