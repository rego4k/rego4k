package rego4k.compiler.compiled

import rego4k.ast.RuleKind
import rego4k.types.Type
import rego4k.values.Value

/**
 * The result of a compile: the rules of all the modules, in a tree that has the shape of the data document.
 * For example, the rule `allow` in `package authz` is at `root.children["authz"].children["allow"]`.
 */
class CompiledPolicy(
    val root: RuleNode,
    /** The types of the rules, by their paths in the data document. The compiler examines the types of a query with them. */
    val ruleTypes: Map<List<Value>, Type>,
    /**
     * The package of each module, in the order of the modules. `package a.b` is `["a", "b"]`. A bundle checks them
     * against the roots of its manifest, so a cached policy does not need a parse for the check.
     */
    val packages: List<List<String>>,
) {

    /**
     * The number of args of the user function [name], for example 2 for `data.example.f` with `f(x, y) := x + y`
     * in `package example`. If [name] is not a user function, this is null.
     */
    fun functionArity(name: String): Int? {
        if (!name.startsWith("data.")) return null
        val node = root.find(name.removePrefix("data.").split('.'))
        return node?.rules?.firstOrNull { it.kind == RuleKind.FUNCTION }?.arity
    }
}
