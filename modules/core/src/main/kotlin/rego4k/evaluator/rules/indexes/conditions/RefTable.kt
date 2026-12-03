package rego4k.evaluator.rules.indexes.conditions

import rego4k.ast.sources.Location
import rego4k.optins.Rego4kVolatile

/**
 * The cost of a ref that a rule reaches by more than one value (OPA's `alternation`). A ref with a higher cost becomes a
 * lower level of the trie.
 * - [CONVERGING]: the values of the rule meet again in one node of the trie, and the path of the rule continues there.
 * - [TERMINAL]: the rule hangs off each value, and the trie does not examine the refs below this level for the rule.
 *   Affixes (`startswith`) are terminal.
 */
@Rego4kVolatile enum class Alternation { NONE, CONVERGING, TERMINAL }

/**
 * The refs that the conditions of a set of rules read, in the order that the index first reads them, with the
 * statistics that give the order of the levels of the trie (OPA's `refTable` and `refStats`).
 */
@Rego4kVolatile class RefTable {
    /** Each ref, as the index first read it: thus it keeps the location of its first occurrence. */
    private val refs = LinkedHashMap<IndexRef, IndexRef>()

    /** For each ref, the number of times that it took part in the conditions of a rule. */
    private val counts = HashMap<IndexRef, Int>()

    private val alternations = HashMap<IndexRef, Alternation>()

    /** The first form of [ref] in this table. If the table does not have [ref], it adds it. */
    fun intern(ref: IndexRef): IndexRef = refs.getOrPut(ref) { ref }

    /** Records that [ref] took part [n] times in the conditions of a rule. */
    fun count(ref: IndexRef, n: Int) {
        counts.merge(ref, n, Int::plus)
    }

    /** Records that a rule reaches [ref] by more than one value, with the cost [kind]. The highest cost stays. */
    fun alternate(ref: IndexRef, kind: Alternation) {
        alternations.merge(ref, kind, ::maxOf)
    }

    /**
     * The refs that took part in a condition, in the order of the levels of the trie (OPA's `Sorted`): first by their
     * cost (see [Alternation]), then the ref with more conditions first, then by the location of their head, then in
     * the order that the index read them.
     */
    fun sorted(): List<IndexRef> = refs.values.filter { (counts[it] ?: 0) > 0 }.sortedWith(
        compareBy<IndexRef> { alternations[it] ?: Alternation.NONE }
            .thenByDescending { counts[it] }
            .thenComparator { a, b -> compareLocations(a.location, b.location) }
    )
}

/** Compares two locations as OPA's `Location.Compare` does: by file, row and column. A null location comes last. */
private fun compareLocations(a: Location?, b: Location?): Int = when {
    a == null && b == null -> 0
    a == null -> 1
    b == null -> -1
    else -> compareValuesBy(a, b, { it.file }, { it.row }, { it.col })
}
