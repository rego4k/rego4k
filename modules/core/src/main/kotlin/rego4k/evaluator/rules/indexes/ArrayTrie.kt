package rego4k.evaluator.rules.indexes

import rego4k.ast.terms.Term
import rego4k.evaluator.rules.indexes.conditions.IndexRef
import rego4k.evaluator.rules.indexes.conditions.scalarOf
import rego4k.values.Value
import java.util.BitSet
import rego4k.optins.Rego4kVolatile

/**
 * The array conditions of a [Level] (OPA's `arrayTrie`), one level for each position of the array. A scalar item must
 * be equal. Another item (a var, an array, an object or a set) matches any item. The arrays must have the same size.
 */
@Rego4kVolatile class ArrayTrie {
    private var any: ArrayTrie? = null
    private val scalars = HashMap<Value, ArrayTrie>()

    /** The node of the arrays that end at this position. */
    private var end: TrieNode? = null

    /** The node that a path with the array [items] continues from, for the items from the position [from]. */
    fun insert(items: List<Term>, from: Int): TrieNode {
        if (from == items.size) return end ?: TrieNode().also { end = it }
        val next = scalarOf(items[from])?.let { scalars.getOrPut(it) { ArrayTrie() } } ?: any ?: ArrayTrie().also { any = it }
        return next.insert(items, from + 1)
    }

    /** Adds the rules that the array value [items], from the position [from], reaches to [hits]. */
    fun traverse(items: List<Term>, from: Int, resolve: (IndexRef) -> Term?, hits: BitSet) {
        if (from == items.size) {
            end?.traverse(resolve, hits)
            return
        }
        any?.traverse(items, from + 1, resolve, hits)
        scalarOf(items[from])?.let { scalars[it]?.traverse(items, from + 1, resolve, hits) }
    }
}
