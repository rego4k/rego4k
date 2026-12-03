package rego4k.caches.lru

import rego4k.ast.traversals.nodes
import rego4k.compiler.compiled.CompiledPolicy
import rego4k.compiler.compiled.RuleNode
import rego4k.optins.Rego4kVolatile

/** The estimated size of a compiled policy with no rules. */
private const val BYTES_OF_POLICY = 1000L

/** The estimated size of each node (a term or an expression) of a compiled rule, with its share of the rule index. */
private const val BYTES_OF_NODE = 230L

/**
 * The estimated retained size in bytes of the policy and of its rule indexes: [BYTES_OF_POLICY], and [BYTES_OF_NODE]
 * for each node of each compiled rule.
 *
 * `OpaPolicySizeTest` (in `rego4k-builtins-stdlib-impure`) measures the real retained size of each set of modules of
 * OPA's conformance suite with JOL. The constants are a least-squares fit to these measurements. These are the results
 * for 2342 policies of 1.1 KB to 680 KB:
 * - The number of nodes has a correlation of 0.990 with the real size. The estimate is 0.32 to 2.13 times the real size.
 * - The number of characters of the source has a correlation of 0.818. That estimate is 0.38 to 6.26 times the real size.
 *
 * A long string literal makes the estimate too small, because it is one node.
 */
@Rego4kVolatile fun CompiledPolicy.estimatedBytes(): Long {
    var nodes = 0L
    val pending = ArrayDeque(listOf(root))
    while (pending.isNotEmpty()) {
        val node: RuleNode = pending.removeLast()
        pending.addAll(node.children.values)
        nodes += node.rules.sumOf { it.rule.nodes().count().toLong() }
    }
    return BYTES_OF_POLICY + BYTES_OF_NODE * nodes
}
