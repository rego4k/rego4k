package rego4k.evaluator.rules.indexes

import rego4k.ast.Rule
import rego4k.ast.terms.*
import rego4k.ast.traversals.terms
import rego4k.evaluator.rules.indexes.conditions.*
import java.util.BitSet

/** The branches of the group [group] of a [RuleIndex] that the index keeps, in order: a rule and its `else` branches. */
internal class Candidate(val group: Int, val branches: List<Rule.Defined>)

/**
 * OPA's rule index of a set of rules (`baseDocEqIndex` in `v1/ast/index.go`). It excludes the rules whose conditions on
 * the input, the base data or the args of a function cannot hold. OPA does not evaluate these rules, so their errors
 * and conflicts do not occur.
 *
 * Each of the [groups] is a rule and its `else` branches. Each branch has an id: its position in the flat list of the
 * branches. [isVirtual] tells if a ref has rules: OPA does not index such a ref.
 *
 * The index reads the conditions of each branch (see [RefIndices]) and puts them in a trie. Each ref with a value
 * condition is a level of the trie, in the order of [RefTable.sorted]. The path of a branch goes through the levels
 * of its conditions. A lookup walks the trie with the values of the refs: a branch is a candidate if the walk reaches
 * the end of its path. A ref with only "is defined" conditions is not a level: a branch that needs it is a candidate
 * only if the ref is defined.
 *
 * ```rego
 * allow if {
 *     1 / 0 == 1
 *     input.role in ["admin", "owner"]
 * }
 * # With input.role = "user", OPA does not evaluate the rule, so the error of 1 / 0 does not occur.
 * ```
 */
internal class RuleIndex(groups: List<List<Rule.Defined>>, isVirtual: (IndexRef) -> Boolean) {
    private val branches = groups.flatten()
    private val groupOf = groups.flatMapIndexed { g, branches -> branches.map { g } }
    private val root = TrieNode()

    /** For each id, the refs that must be defined and that are not levels of the trie. */
    private val required = HashMap<Int, List<IndexRef>>()

    init {
        val table = RefTable()
        val conditions = branches.map { branch ->
            RefIndices(branch.head.args, isVirtual, table).also { indices ->
                val constants = HashMap<String, Term>()
                if (!skipsIndexing(branch)) opaBody(branch.body).forEach { indices.update(it, constants) }
            }
        }
        val valued = conditions.flatMap { it.entries }.filter { !it.isVar }.map { it.ref }.toSet()
        val (levels, unvalued) = table.sorted().partition { it in valued }
        for ((id, c) in conditions.withIndex()) {
            insertPath(levels, c.entries, id)
            unvalued.filter { ref -> c.entries.any { it.ref == ref } }.takeIf { it.isNotEmpty() }?.let { required[id] = it }
        }
    }

    /**
     * Adds the path of the branch [id] with the conditions [path] to the trie (OPA's `insertPath`). At each level, the
     * path continues in the node of the conditions of the branch on the ref of the level. If a branch has more than one
     * value for a ref, the values are alternatives:
     * - If the values are scalars, they meet again in one node, and the path continues there.
     * - If a value is not a scalar, or if no condition remains, the branch ends at the node of each value.
     *   Then the trie does not examine the conditions of the branch on the levels below.
     * The path ends after the last level of its conditions.
     */
    private fun insertPath(levels: List<IndexRef>, path: List<RefIndex>, id: Int) {
        var node = root
        var remaining = path.size
        for (level in levels) {
            if (remaining == 0) break
            var values = path.filter { it.ref == level }
            remaining -= values.size
            if (values.size > 1) values.filter { !it.isVar }.takeIf { it.isNotEmpty() }?.let { values = it }
            val next = node.next(level)
            node = when {
                values.isEmpty() -> next.insertUndefined()
                values.size == 1 || values.all { it.isVar } -> values.map(next::insert).first()
                remaining == 0 || values.any { it.isComposite } -> {
                    values.forEach { next.insert(it).rules += id }
                    return
                }
                else -> next.insertAlternatives(values)
            }
        }
        node.rules += id
    }

    /**
     * The candidates for the values that [resolve] gives (OPA's `Lookup` and `gather`): the groups with a branch that
     * the walk of the trie reaches, and whose required refs are defined. The first branch of a
     * group that the index keeps comes first, and the next kept `else` branch takes the place of an excluded one.
     */
    fun lookup(resolve: (IndexRef) -> Term?): List<Candidate> {
        val hits = BitSet()
        root.traverse(resolve, hits)
        val candidates = mutableListOf<Candidate>()
        var kept = mutableListOf<Rule.Defined>()
        var id = hits.nextSetBit(0)
        while (id >= 0) {
            if (required[id].orEmpty().all { resolve(it) != null }) {
                if (candidates.lastOrNull()?.group != groupOf[id]) {
                    kept = mutableListOf()
                    candidates += Candidate(groupOf[id], kept)
                }
                kept += branches[id]
            }
            id = hits.nextSetBit(id + 1)
        }
        return candidates
    }
}

/** Returns true if OPA does not index [branch]: it has a `print` call. OPA must not lose the output of `print`. */
private fun skipsIndexing(branch: Rule.Defined): Boolean = branch.terms().any { it is Call && it.opName == "print" }
