package rego4k.compiler.checks

import rego4k.ast.Rule
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.traversals.terms
import rego4k.errors.RegoException
import rego4k.values.Str
import rego4k.values.Value

/**
 * A branch of a rule and its [path] in the data document: the leading scalars of its full ref, for example `["a", "p"]` for
 * `p[x]` in `package a`. The rule refers to its globals by refs into `data` (see `safevars/Expansion.kt`).
 */
internal class RulePath(val path: List<Value>, val rule: Rule) {
    /**
     * The paths that the rule uses: the paths of its refs into `data`, and the functions that it calls.
     * A key that is not a scalar is null: it can select each key.
     */
    val uses: List<List<Value?>> = rule.terms().mapNotNull { t ->
        when {
            t is Ref && t.headVar?.name == "data" -> t.path.map { (it as? Scalar)?.value }
            t is Call && t.op.headVar?.name == "data" -> t.op.path.map { (it as? Scalar)?.value }
            else -> null
        }
    }.toList()

    /** True if this rule uses the rule [other]: a path that it uses can select a document of [other], or a document that holds [other]. */
    fun dependsOn(other: RulePath) = uses.any(other::selectedBy)

    /** True if the path [use] can select a document of this rule, or a document that holds this rule. A null key selects each key. */
    fun selectedBy(use: List<Value?>) = use.zip(path).all { (u, p) -> u == null || u == p }

    /** The path as OPA prints a rule in an error: `data.a.p`. */
    override fun toString() = "data" + path.joinToString("") { if (it is Str) ".${it.value}" else "[$it]" }
}

/**
 * The recursion errors of [rules] (`checkRecursion` in OPA): a rule cannot use itself, directly or through other rules.
 * Each rule on a cycle has an error, for example "rule data.p.p is recursive: data.p.p -> data.p.q -> data.p.p".
 */
internal fun recursion(rules: List<RulePath>): List<RegoException> {
    val edges = rules.associateWith { r -> rules.filter { r.dependsOn(it) } }
    return rules.mapNotNull { start ->
        cycle(start, edges)?.let { path ->
            RegoException(RegoException.RECURSION, "rule $start is recursive: ${path.joinToString(" -> ")}", start.rule.location)
        }
    }
}

/** The shortest path from [start] back to [start], or null if there is none. */
private fun cycle(start: RulePath, edges: Map<RulePath, List<RulePath>>): List<RulePath>? {
    val previous = HashMap<RulePath, RulePath>()
    val queue = ArrayDeque(listOf(start))
    while (queue.isNotEmpty()) {
        val r = queue.removeFirst()
        for (next in edges.getValue(r)) {
            if (next === start) return generateSequence(r) { if (it === start) null else previous[it] }.toList().reversed() + start
            if (next !in previous) { previous[next] = r; queue += next }
        }
    }
    return null
}
