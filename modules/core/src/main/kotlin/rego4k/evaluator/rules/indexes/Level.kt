package rego4k.evaluator.rules.indexes

import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.evaluator.rules.indexes.conditions.Affix
import rego4k.evaluator.rules.indexes.conditions.GlobSplit
import rego4k.evaluator.rules.indexes.conditions.IndexRef
import rego4k.evaluator.rules.indexes.conditions.RefIndex
import rego4k.evaluator.rules.indexes.conditions.elements
import rego4k.evaluator.rules.indexes.conditions.items
import rego4k.evaluator.rules.indexes.conditions.scalarOf
import rego4k.values.Str
import rego4k.values.Value
import java.util.BitSet
import rego4k.optins.Rego4kVolatile

/**
 * A level of the trie of a [RuleIndex] (OPA's `levelDetail`): it reads the value at [ref], and continues in the nodes
 * that the value reaches. A rule reaches a node of the level by its conditions on [ref] (see [insert]).
 */
@Rego4kVolatile class Level(private val ref: IndexRef) {
    /** The node of the rules that only need the value to be defined, or that admit an object or a set. */
    private var any: TrieNode? = null

    /** The node of the rules with no condition on [ref]. */
    private var undefined: TrieNode? = null

    private var array: ArrayTrie? = null
    private val scalars = HashMap<Value, TrieNode>()

    /** The nodes of the rules that need an element of a collection (`"a" in input.xs`), by the element. */
    private val members = HashMap<Value, TrieNode>()

    private val globs = mutableListOf<GlobSplit>()
    private val prefixes = HashMap<String, TrieNode>()
    private val suffixes = HashMap<String, TrieNode>()

    /** The nodes where the alternative values of a rule meet again (see [insertAlternatives]), by value. */
    private val alternatives = HashMap<Value, MutableList<TrieNode>>()
    private val memberAlternatives = HashMap<Value, MutableList<TrieNode>>()

    /** The node of the rules with no condition on [ref]. */
    fun insertUndefined(): TrieNode = undefined ?: TrieNode().also { undefined = it }

    /** The node that a path with the condition [index] on [ref] continues from (OPA's `insertInto`). */
    fun insert(index: RefIndex): TrieNode {
        index.glob?.let { if (it !in globs) globs += it }
        return when {
            index.affix == Affix.PREFIX -> prefixes.getOrPut(string(index.value)) { TrieNode() }
            index.affix == Affix.SUFFIX -> suffixes.getOrPut(string(index.value)) { TrieNode() }
            index.member -> members.getOrPut(scalarOf(index.value)!!) { TrieNode() }
            else -> insertValue(index.value)
        }
    }

    /** OPA's `insertValue`: a var, an object and a set go to [any]. */
    private fun insertValue(value: Term): TrieNode {
        if (value is Var) return anyNode()
        scalarOf(value)?.let { return scalars.getOrPut(it) { TrieNode() } }
        items(value)?.let { return (array ?: ArrayTrie().also { array = it }).insert(it, 0) }
        return anyNode()
    }

    private fun anyNode(): TrieNode = any ?: TrieNode().also { any = it }

    /**
     * The one node that a path with the alternative scalar [values] on [ref] continues from (OPA's
     * `insertAlternatives`). Each value reaches this node.
     */
    fun insertAlternatives(values: List<RefIndex>): TrieNode {
        val converge = TrieNode()
        for (index in values) {
            index.glob?.let { if (it !in globs) globs += it }
            val keys = if (index.member) memberAlternatives else alternatives
            keys.getOrPut(scalarOf(index.value)!!) { mutableListOf() } += converge
        }
        return converge
    }

    /**
     * Adds the rules that the value at [ref] reaches to [hits] (OPA's `traverse`). An undefined value reaches only the
     * rules with no condition on [ref].
     */
    fun traverse(resolve: (IndexRef) -> Term?, hits: BitSet) {
        undefined?.traverse(resolve, hits)
        val value = resolve(ref) ?: return
        any?.traverse(resolve, hits)
        traverseValue(value, resolve, hits)
        if (members.isNotEmpty() || memberAlternatives.isNotEmpty()) traverseMembers(value, resolve, hits)
        if (prefixes.isNotEmpty() || suffixes.isNotEmpty()) traverseAffixes(value, resolve, hits)
        for (glob in globs) glob.segments(value)?.let { array?.traverse(it, 0, resolve, hits) }
    }

    /** OPA's `traverseMembers`: each scalar element of a collection reaches the nodes of its member conditions. */
    private fun traverseMembers(collection: Term, resolve: (IndexRef) -> Term?, hits: BitSet) {
        for (element in elements(collection)) {
            val scalar = scalarOf(element) ?: continue
            members[scalar]?.traverse(resolve, hits)
            memberAlternatives[scalar]?.forEach { it.traverse(resolve, hits) }
        }
    }

    /**
     * OPA's `traversePrefixes` and `traverseSuffixes`: a string reaches the nodes of its prefixes and suffixes. A
     * collection does this for each string element, as `strings.any_prefix_match` takes a collection of strings too.
     */
    private fun traverseAffixes(value: Term, resolve: (IndexRef) -> Term?, hits: BitSet) {
        val strings = if (scalarOf(value) is Str) listOf(value) else elements(value)
        for (s in strings.mapNotNull { (scalarOf(it) as? Str)?.value }) {
            prefixes.forEach { (base, node) -> if (s.startsWith(base)) node.traverse(resolve, hits) }
            suffixes.forEach { (base, node) -> if (s.endsWith(base)) node.traverse(resolve, hits) }
        }
    }

    /** OPA's `traverseValue`: an array goes into the array trie, and a scalar to its nodes. */
    private fun traverseValue(value: Term, resolve: (IndexRef) -> Term?, hits: BitSet) {
        items(value)?.let { array?.traverse(it, 0, resolve, hits) }
        val scalar = scalarOf(value) ?: return
        scalars[scalar]?.traverse(resolve, hits)
        alternatives[scalar]?.forEach { it.traverse(resolve, hits) }
    }
}

/** The string of the scalar [t]. An affix condition always has a string. */
private fun string(t: Term) = (scalarOf(t) as Str).value
