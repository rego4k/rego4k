package rego4k.evaluator.rules

import rego4k.ast.Rule
import rego4k.ast.RuleKind
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.compiler.compiled.CompiledRule
import rego4k.compiler.compiled.RuleNode
import rego4k.values.Str
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/** True if the node has rules that give a value to the data document: all rules that are not functions. */
@Rego4kVolatile val RuleNode.hasValueRules get() = rules.any { it.kind != RuleKind.FUNCTION }

/** True if the node has function rules. A function is not a part of the data document. */
@Rego4kVolatile val RuleNode.hasFunctions get() = rules.any { it.kind == RuleKind.FUNCTION }

/**
 * True if the node has value rules, and they are complete rules: single-value rules with no suffix after the path of
 * the node. The other value rules are partial rules: `contains` rules, and rules with a suffix (`p[x] := v`).
 */
@Rego4kVolatile val RuleNode.hasCompleteRules
    get() = hasValueRules && rules.all { it.kind == RuleKind.FUNCTION || it.isDefault || (it.kind == RuleKind.SINGLE && it.suffix.isEmpty()) }

/**
 * A partial rule of a node, or a rule of a node below it. The [keys] are the path from the node to the node of the rule.
 *
 * ```rego
 * package example
 * a[k] := 1 if k := "x"      # at node a: keys [], ref [k]
 * a.b := 2                   # at node a.b: for node a, keys ["b"], ref ["b"]
 * ```
 */
@Rego4kVolatile class NodeRule(val keys: List<Value>, val rule: CompiledRule) {
    /** The first branch of the rule. OPA does not evaluate the `else` branches of partial rules. */
    val branch: Rule.Defined get() = rule.elseChain.first()

    /** The terms of the head ref after the node: the [keys], then the suffix of the rule. */
    val ref: List<Term> = keys.map { Scalar(it) } + rule.suffix
}

/**
 * The rules that make the value of the partial rules of [node], as OPA indexes them (`buildRuleIndices`):
 * - If a rule of [node] has a suffix with a var, the rules of [node] and of all the nodes below it, in the order of
 *   the keys. The rules below give the value at their keys, inside the value of [node].
 * - If not, only the rules of [node].
 *
 * The list has no `default` rules: OPA does not use a `default` rule for partial rules.
 *
 * ```rego
 * package example
 * a[k] := 1 if k := "x"
 * a.b := 2
 * default a.c := 3
 * # The rules of node a are a[k] and a.b. data.example.a is {"x": 1, "b": 2}: the default rule a.c does not apply.
 * ```
 *
 * [RuleIndexes] collects them one time for each node with partial rules.
 */
@Rego4kVolatile fun collectNodeRules(node: RuleNode): List<NodeRule> {
    val own = node.rules.filter { it.kind != RuleKind.FUNCTION && !it.isDefault }
    return if (own.all { it.suffix.isEmpty() }) own.map { NodeRule(emptyList(), it) }
    else buildList { addRulesBelow(node, emptyList()) }
}

/** Adds the value rules of [node] and of the nodes below it, in the order of their keys. [keys] is the path to [node]. */
private fun MutableList<NodeRule>.addRulesBelow(node: RuleNode, keys: List<Value>) {
    node.rules.filter { it.kind != RuleKind.FUNCTION && !it.isDefault }.forEach { add(NodeRule(keys, it)) }
    for (name in node.children.keys.map { Str(it) }.sorted()) addRulesBelow(node.children.getValue(name.value), keys + name)
}
