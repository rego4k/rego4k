package rego4k.evaluator.rules.indexes

import rego4k.ast.terms.Term
import rego4k.evaluator.rules.indexes.conditions.IndexRef
import java.util.BitSet
import rego4k.optins.Rego4kVolatile

/**
 * A node of the trie of a [RuleIndex] (OPA's `trieNode`). The [rules] are the ids of the rules whose path ends at this
 * node. [next] is the level below the node, if a path continues below it.
 */
@Rego4kVolatile class TrieNode {
    val rules = mutableListOf<Int>()
    private var next: Level? = null

    /** The level below this node, for [ref]. All the paths through a node have the same level below it. */
    fun next(ref: IndexRef): Level = next ?: Level(ref).also { next = it }

    /** Adds the rules of this node and of the nodes below it that the values from [resolve] reach to [hits]. */
    fun traverse(resolve: (IndexRef) -> Term?, hits: BitSet) {
        rules.forEach(hits::set)
        next?.traverse(resolve, hits)
    }
}
