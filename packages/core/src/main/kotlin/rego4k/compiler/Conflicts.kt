package rego4k.compiler

import rego4k.errors.RegoException
import rego4k.ast.RuleKind
import rego4k.compiler.compiled.RuleNode

/**
 * Throws a type error if the rules at one path conflict: a function together with a rule that is not a function,
 * or functions with different arities. This examines [node] and all the nodes below it.
 */
internal fun checkConflicts(node: RuleNode, path: List<String>) {
    val kinds = node.rules.map { it.kind }.toSet()
    val arities = node.rules.filter { it.kind == RuleKind.FUNCTION }.map { it.arity }.toSet()
    if ((RuleKind.FUNCTION in kinds && kinds.size > 1) || arities.size > 1)
        throw RegoException(RegoException.TYPE, "conflicting rules data.${path.joinToString(".")} found", node.rules.first().rule.location)
    node.children.forEach { (name, child) -> checkConflicts(child, path + name) }
}
