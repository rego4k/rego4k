package rego4k.compiler.checks.graphs

import rego4k.ast.Rule
import rego4k.ast.terms.Scalar
import rego4k.compiler.compiled.RuleNode
import rego4k.optins.Rego4kVolatile
import rego4k.values.Str
import rego4k.values.Value

/**
 * A branch of a rule and its [path] in the data document: the leading scalars of its full ref, for example `["a", "p"]` for
 * `p[x]` in `package a`. The rule refers to its globals by refs into `data` (see `safevars/Expansion.kt`).
 */
@Rego4kVolatile
class RulePath(val path: List<Value>, val rule: Rule) {
    /**
     * The paths that the rule uses: the paths of its refs into `data`, and the functions that it calls.
     * A key that is not known is null: it can select each key (see [ruleUses]).
     */
    val uses: List<List<Value?>> = generateSequence(rule) { (it as? Rule.Defined)?.elseRule }.flatMap(::ruleUses).toList()

    /** The keys of the ref of the rule after its [path], for example `[null, "foo"]` for `p[x].foo`. A key that is not a scalar is null. */
    private val suffix: List<Value?> = rule.head.ref.path.dropWhile { it is Scalar }.map { (it as? Scalar)?.value }

    /** True if [keys] can select a document of the rule below its [path], or a document that holds one. */
    fun intersects(keys: List<Value?>): Boolean = suffix.zip(keys).all { (a, b) -> a == null || b == null || a == b }

    /** The path as OPA prints a rule in an error: `data.a.p`. */
    override fun toString() = "data" + path.joinToString("") { if (it is Str) ".${it.value}" else "[$it]" }
}

/**
 * The [rules] of a policy and the rules that each one uses. A path that a rule uses selects a rule if it can select a
 * document of the rule, or a document that holds the rule: the path of the rule starts with the path that it uses, or
 * the other way around. A null key of a path selects each key. A rule uses each rule that one of its paths selects.
 *
 * A tree of the paths of the rules finds the rules that a path selects. Thus the time grows with the number of uses and
 * of the rules that they select, not with the number of rules for each use. The functions give the rules in the order
 * of [rules].
 */
@Rego4kVolatile
class RuleGraph(val rules: List<RulePath>) {
    /** A node of the tree of paths: the indexes of the rules with the path of the node, and the nodes below it. */
    private class Node {
        val rules = mutableListOf<Int>()
        val children = HashMap<Value, Node>()
    }

    private val root = Node().also { root ->
        rules.forEachIndexed { i, r -> r.path.fold(root) { node, key -> node.children.getOrPut(key) { Node() } }.rules += i }
    }

    private val index = rules.withIndex().associate { (i, r) -> r to i }

    private val uses: List<List<Int>> by lazy { rules.map { r -> r.uses.flatMap(::selected).toSortedSet().toList() } }

    private val usedBy: List<List<Int>> by lazy {
        val out = List(rules.size) { mutableListOf<Int>() }
        uses.forEachIndexed { i, used -> used.forEach { out[it] += i } }
        out
    }

    /** The rules that [rule] uses. */
    fun uses(rule: RulePath): List<RulePath> = uses[index.getValue(rule)].map(rules::get)

    /** The rules that use [rule]. */
    fun usedBy(rule: RulePath): List<RulePath> = usedBy[index.getValue(rule)].map(rules::get)

    /** The rules that the path [use] selects. */
    fun selectedBy(use: List<Value?>): List<RulePath> = selected(use).sorted().map(rules::get)

    /**
     * The rules [start], and the rules that use them, directly or through other rules. Each step adds the rules that use
     * a rule of the step before it, in the order of [rules].
     */
    fun withUsers(start: List<RulePath>): List<RulePath> {
        val found = LinkedHashSet(start)
        var added = start
        while (added.isNotEmpty()) {
            added = added.flatMapTo(sortedSetOf()) { usedBy[index.getValue(it)] }.map(rules::get).filter { it !in found }
            found += added
        }
        return found.toList()
    }

    /**
     * The rules in an order where a rule comes after the rules that it uses. A cycle stops at the rule where it starts.
     * The depth-first walk uses a loop with a stack, so a long chain of rules does not overflow the stack.
     */
    fun dependencyOrder(): List<RulePath> {
        val out = LinkedHashSet<RulePath>()
        val visited = HashSet<RulePath>()
        for (start in rules) {
            if (!visited.add(start)) continue
            val stack = ArrayDeque(listOf(start to uses(start).iterator()))
            while (stack.isNotEmpty()) {
                val (rule, used) = stack.last()
                val next = used.asSequence().firstOrNull { visited.add(it) }
                if (next != null) stack.addLast(next to uses(next).iterator()) else { stack.removeLast(); out += rule }
            }
        }
        return out.toList()
    }

    /** The shortest path of uses from [start] back to [start], or null if [start] is not recursive. */
    fun cycle(start: RulePath): List<RulePath>? {
        val previous = HashMap<RulePath, RulePath>()
        val queue = ArrayDeque(listOf(start))
        while (queue.isNotEmpty()) {
            val r = queue.removeFirst()
            for (next in uses(r)) {
                if (next === start) return generateSequence(r) { if (it === start) null else previous[it] }.toList().reversed() + start
                if (next !in previous) { previous[next] = r; queue += next }
            }
        }
        return null
    }

    /**
     * The indexes of the rules that the path [use] selects: the rules whose path is a prefix of [use], and the rules
     * whose path starts with [use]. A null key of [use] selects each key.
     */
    private fun selected(use: List<Value?>): List<Int> {
        val out = mutableListOf<Int>()
        var nodes = listOf(root)
        for ((i, key) in use.withIndex()) {
            nodes.forEach { node -> out += node.rules.filter { rules[it].intersects(use.drop(i)) } }
            nodes = if (key == null) nodes.flatMap { it.children.values } else nodes.mapNotNull { it.children[key] }
        }
        val below = ArrayDeque(nodes)
        while (below.isNotEmpty()) {
            val node = below.removeLast()
            out += node.rules
            below += node.children.values
        }
        return out
    }

    companion object {
        /** The graph of the rules of the tree at [root], with their paths in the data document. */
        fun of(root: RuleNode): RuleGraph = RuleGraph(rulePaths(root, emptyList()))

        /** The rules of the tree at [node], with their paths in the data document. [path] is the path of [node]. */
        private fun rulePaths(node: RuleNode, path: List<String>): List<RulePath> =
            node.rules.flatMap { r ->
                val scalars = r.suffix.takeWhile { it is Scalar }.map { (it as Scalar).value }
                r.elseChain.ifEmpty { listOf(r.rule) }.map { RulePath(path.map(::Str) + scalars, it) }
            } + node.children.flatMap { (name, child) -> rulePaths(child, path + name) }
    }
}
