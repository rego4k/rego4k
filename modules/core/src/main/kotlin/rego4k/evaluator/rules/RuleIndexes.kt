package rego4k.evaluator.rules

import rego4k.ast.RuleKind
import rego4k.compiler.compiled.RuleNode
import rego4k.evaluator.rules.indexes.RuleIndex
import rego4k.values.Str
import rego4k.values.Value
import java.util.IdentityHashMap
import rego4k.optins.Rego4kVolatile

/**
 * The rule index of each node of the rule tree under [root] that has rules (see [RuleIndex]), and the rules of each
 * node with partial rules (see [collectNodeRules]). As OPA's compiler does (`buildRuleIndices`), rego4k builds them one
 * time for a policy, before its first query. They do not depend on a query, so all the queries of the policy share
 * them. Nothing changes them after the build, so concurrent queries can read them.
 *
 * The rules of a node are its functions, its complete rules, or its partial rules. The index has no `default` rule.
 */
class RuleIndexes(private val root: RuleNode) {
    private val indexes = IdentityHashMap<RuleNode, RuleIndex>()
    private val nodeRules = IdentityHashMap<RuleNode, List<NodeRule>>()

    init {
        val nodes = ArrayDeque(listOf(root))
        while (nodes.isNotEmpty()) {
            val node = nodes.removeLast()
            nodes.addAll(node.children.values)
            if (node.rules.isNotEmpty()) indexes[node] = build(node)
        }
    }

    /** The rule index of [node]. The node must have rules. */
    @Rego4kVolatile fun index(node: RuleNode): RuleIndex = indexes.getValue(node)

    /** The rules that make the value of the partial rules of [node] (see [collectNodeRules]). */
    @Rego4kVolatile fun nodeRules(node: RuleNode): List<NodeRule> = nodeRules.getValue(node)

    private fun build(node: RuleNode): RuleIndex {
        val rules = when {
            node.hasFunctions -> node.rules.filter { it.kind == RuleKind.FUNCTION && !it.isDefault }
            node.hasCompleteRules -> node.rules.filter { it.kind != RuleKind.FUNCTION && !it.isDefault }
            else -> null
        }
        val groups = rules?.map { it.elseChain } ?: collectNodeRules(node).also { nodeRules[node] = it }.map { listOf(it.branch) }
        // As in OPA, a partial object rule has no constant for the early exit (see [CompiledRule.isPartialObject]).
        val constants = rules?.flatMap { r -> r.elseChain.map { if (r.isPartialObject) null else headConstant(it) } }
        return RuleIndex(groups, { it.root == "data" && isVirtual(it.path) }, constants)
    }

    /** Returns true if the data path [path] has rules, so OPA does not index it (`TreeNode.isVirtual`). */
    private fun isVirtual(path: List<Value>): Boolean {
        var node = root
        for (key in path) {
            node = (key as? Str)?.let { node.children[it.value] } ?: return false
            if (node.rules.isNotEmpty()) return true
        }
        return true
    }
}
