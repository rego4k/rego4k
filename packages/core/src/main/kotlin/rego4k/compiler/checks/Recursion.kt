@file:OptIn(Rego4kVolatile::class)

package rego4k.compiler.checks

import rego4k.optins.Rego4kVolatile
import rego4k.errors.RegoException

/**
 * The recursion errors of the rules of [graph] (`checkRecursion` in OPA): a rule cannot use itself, directly or through
 * other rules. Each rule on a cycle has an error, for example "rule data.p.p is recursive: data.p.p -> data.p.q -> data.p.p".
 */
internal fun recursion(graph: RuleGraph): List<RegoException> {
    val candidates = cycleCandidates(graph)
    return graph.rules.filter { it in candidates }.mapNotNull { start ->
        cycle(start, graph)?.let { path ->
            RegoException(RegoException.RECURSION, "rule $start is recursive: ${path.joinToString(" -> ")}", start.rule.location)
        }
    }
}

/**
 * The rules that can be on a cycle. The function removes each rule that no remaining rule uses, and each rule that uses
 * no remaining rule, until no such rule is left. A rule on a cycle uses a rule of the cycle, and a rule of the cycle uses
 * it, so it remains. Thus the search for a cycle starts only from the remaining rules, and the check of a long chain of
 * rules takes a time that grows linearly with its length.
 */
private fun cycleCandidates(graph: RuleGraph): Set<RulePath> {
    val remaining = graph.rules.toMutableSet()
    val uses = graph.rules.associateWithTo(HashMap()) { graph.uses(it).size }
    val usedBy = graph.rules.associateWithTo(HashMap()) { graph.usedBy(it).size }
    val removable = ArrayDeque(graph.rules.filter { uses.getValue(it) == 0 || usedBy.getValue(it) == 0 })
    while (removable.isNotEmpty()) {
        val r = removable.removeFirst()
        if (!remaining.remove(r)) continue
        graph.uses(r).filter { it in remaining }.forEach { if (usedBy.merge(it, -1, Int::plus) == 0) removable += it }
        graph.usedBy(r).filter { it in remaining }.forEach { if (uses.merge(it, -1, Int::plus) == 0) removable += it }
    }
    return remaining
}

/** The shortest path from [start] back to [start], or null if there is none. */
private fun cycle(start: RulePath, graph: RuleGraph): List<RulePath>? {
    val previous = HashMap<RulePath, RulePath>()
    val queue = ArrayDeque(listOf(start))
    while (queue.isNotEmpty()) {
        val r = queue.removeFirst()
        for (next in graph.uses(r)) {
            if (next === start) return generateSequence(r) { if (it === start) null else previous[it] }.toList().reversed() + start
            if (next !in previous) { previous[next] = r; queue += next }
        }
    }
    return null
}
