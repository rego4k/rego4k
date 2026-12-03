package rego4k.evaluator.rules.indexes

import rego4k.ast.Expr
import rego4k.ast.Rule
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.ast.traversals.exprs
import rego4k.evaluator.rules.indexes.conditions.*
import rego4k.trampolines.Trampoline
import rego4k.values.Obj
import rego4k.values.SetV
import rego4k.values.Str
import rego4k.values.Value
import java.util.BitSet
import rego4k.optins.Rego4kVolatile

/** The branches of the group [group] of a [RuleIndex] that the index keeps, in order: a rule and its `else` branches. */
@Rego4kVolatile class Candidate(val group: Int, val branches: List<Rule.Defined>)

/**
 * The result of a [RuleIndex.lookup]: the [candidates], and [earlyExit]. If [earlyExit] is true, all the branches of the
 * candidates have the same constant value, so the evaluator can stop at their first solution (see `headConstant`).
 */
@Rego4kVolatile class Lookup(val candidates: List<Candidate>, val earlyExit: Boolean)

/**
 * OPA's rule index of a set of rules (`baseDocEqIndex` in `v1/ast/index.go`). It excludes the rules whose conditions on
 * the input, the base data or the args of a function cannot hold. OPA does not evaluate these rules, so their errors
 * and conflicts do not occur.
 *
 * Each of the [groups] is a rule and its `else` branches. Each branch has an id: its position in the flat list of the
 * branches. [isVirtual] tells if a ref has rules: OPA does not index such a ref. For complete rules and functions,
 * [constants] has the constant value of the head of each branch, by id, or null if the head is not a constant. Partial
 * rules have no [constants]: the evaluator never stops at their first solution. If the evaluator can stop at the first
 * solution of all the branches (see `headConstant`), the index does not examine the memberships of the rules (OPA's
 * `consultsCollections`).
 *
 * The index reads the conditions of each branch (see [RefIndices]) and puts them in a trie. Each ref with a value
 * condition is a level of the trie, in the order of [RefTable.sorted]. The path of a branch goes through the levels
 * of its conditions. A lookup walks the trie with the values of the refs: a branch is a candidate if the walk reaches
 * the end of its path. A ref with only "is defined" conditions is not a level: a branch that needs it on each of its
 * paths is a candidate only if the ref is defined.
 *
 * ```rego
 * allow if {
 *     1 / 0 == 1
 *     input.role in ["admin", "owner"]
 * }
 * # With input.role = "user", OPA does not evaluate the rule, so the error of 1 / 0 does not occur.
 * ```
 */
@Rego4kVolatile class RuleIndex(groups: List<List<Rule.Defined>>, isVirtual: (IndexRef) -> Boolean, private val constants: List<Value?>?) {
    /** The branches of the [groups], in order. The id of a branch is its position. */
    val branches = groups.flatten()
    private val groupOf = groups.flatMapIndexed { g, branches -> branches.map { g } }
    private val root = TrieNode()

    /** For each id, the refs that must be defined and that are not levels of the trie. */
    private val required = HashMap<Int, List<IndexRef>>()

    private val memberships = HashMap<Int, List<Membership>>()

    private val mayEarlyExit = constants != null && sameConstant(constants)

    /**
     * The result of each lookup, if the lookup reads no value: the trie has no levels, no branch needs a defined ref,
     * and the index does not examine memberships. Else null.
     */
    private val unconditional: Lookup?

    init {
        val table = RefTable()
        val conditions = branches.map { branch ->
            RefIndices(branch.head.args, isVirtual, table, null, HashMap(), HashMap()).also { indices ->
                val constants = HashMap<String, Term>()
                if (!skipsIndexing(branch)) Trampoline.run { opaBody(branch.body).forEach { indices.update(it, constants) } }
            }
        }
        val valued = conditions.flatMap { c -> c.entries + c.disjunctions.flatten().flatten() }.filter { !it.isVar }.map { it.ref }.toSet()
        val (levels, unvalued) = table.sorted().partition { it in valued }
        for ((id, c) in conditions.withIndex()) {
            if (c.memberships.isNotEmpty()) memberships[id] = c.memberships
            val paths = c.paths()
            paths.forEach { insertPath(levels, it, id) }
            unvalued.filter { ref -> paths.all { path -> path.any { it.ref == ref } } }.takeIf { it.isNotEmpty() }?.let { required[id] = it }
        }
        unconditional = if (levels.isEmpty() && required.isEmpty() && (mayEarlyExit || memberships.isEmpty())) gather { null } else null
    }

    /**
     * Adds the path of the branch [id] with the conditions [path] to the trie (OPA's `insertPath`). At each level, the
     * path continues in the node of the conditions of the branch on the ref of the level. If a branch has more than one
     * value for a ref, the values are alternatives:
     * - If the values are scalars, they meet again in one node, and the path continues there.
     * - If a value is an affix or not a scalar, or if no condition remains, the branch ends at the node of each value.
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
                remaining == 0 || values.any { it.isAffix || it.isComposite } -> {
                    oneAffixEnd(values).forEach { next.insert(it).rules += id }
                    return
                }
                else -> next.insertAlternatives(values)
            }
        }
        node.rules += id
    }

    /**
     * The candidates for the values that [resolve] gives (OPA's `Lookup` and `gather`): the groups with a branch that
     * the walk of the trie reaches, whose required refs are defined and whose memberships hold. The first branch of a
     * group that the index keeps comes first, and the next kept `else` branch takes the place of an excluded one.
     */
    fun lookup(resolve: (IndexRef) -> Term?): Lookup = unconditional ?: gather(resolve)

    /** The [lookup] of the candidates in the trie. */
    private fun gather(resolve: (IndexRef) -> Term?): Lookup {
        val hits = BitSet()
        root.traverse(resolve, hits)
        val candidates = mutableListOf<Candidate>()
        val keptConstants = mutableListOf<Value?>()
        var kept = mutableListOf<Rule.Defined>()
        var id = hits.nextSetBit(0)
        while (id >= 0) {
            val defined = required[id].orEmpty().all { resolve(it) != null }
            if (defined && (mayEarlyExit || memberships[id].orEmpty().all { it.holds(resolve) })) {
                if (candidates.lastOrNull()?.group != groupOf[id]) {
                    kept = mutableListOf()
                    candidates += Candidate(groupOf[id], kept)
                }
                kept += branches[id]
                keptConstants += constants?.get(id)
            }
            id = hits.nextSetBit(id + 1)
        }
        return Lookup(candidates, constants != null && sameConstant(keptConstants))
    }
}

/** Returns true if all the [values] are constants, and the same constant. */
private fun sameConstant(values: List<Value?>): Boolean = values.all { it != null } && values.distinct().size <= 1

/**
 * Keeps the affixes of one end of the string where [values] have both prefixes and suffixes (OPA's `oneAffixEnd`): the
 * end with the shortest base string. The other values stay. A trie cannot examine both ends of one value.
 */
private fun oneAffixEnd(values: List<RefIndex>): List<RefIndex> {
    fun shortest(affix: Affix) = values.filter { it.affix == affix }.mapNotNull { (scalarOf(it.value) as? Str)?.value?.length }.minOrNull()
    val prefix = shortest(Affix.PREFIX) ?: return values
    val suffix = shortest(Affix.SUFFIX) ?: return values
    val drop = if (suffix > prefix) Affix.PREFIX else Affix.SUFFIX
    return values.filter { it.affix != drop }
}

/**
 * Returns true if the membership holds for the values that [resolve] gives (OPA's `inCollections`): the value at the
 * key is a key of one of the collections. A collection that is not an object or a set holds each key.
 */
private fun Membership.holds(resolve: (IndexRef) -> Term?): Boolean {
    val value = resolve(key) ?: return false
    val keys = if (each) elements(value) else listOf(value)
    return keys.any { k -> collections.any { holdsKey(resolve(it) ?: return@any false, k) } }
}

/** Returns true if [collection] has the key [key]: an object with the key, a set with the element, or another value. */
private fun holdsKey(collection: Term, key: Term): Boolean = when (collection) {
    is ObjectTerm -> collection.entries.any { it.first == key }
    is SetTerm -> key in collection.items
    is Scalar -> when (val v = collection.value) {
        is Obj -> (key as? Scalar)?.let { v[it.value] } != null
        is SetV -> (key as? Scalar)?.let { it.value in v } == true
        else -> true
    }
    else -> true
}

/**
 * Returns true if OPA does not index [branch] (`bodySkipsIndexing`): it has a `print` call, at the top of its body or in
 * the body of `every`, `not`, `and` or `or`. OPA must not lose the output of `print`.
 */
private fun skipsIndexing(branch: Rule.Defined): Boolean = branch.body.any { e ->
    isPrint(e) || (e.kind is Every || e.kind is Not || e.kind is Logic) && e.exprs().any(::isPrint)
}

private fun isPrint(e: Expr) = ((e.kind as? TermExpr)?.term as? Call)?.opName == "print"
