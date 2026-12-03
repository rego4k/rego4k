package rego4k.bundles.shaking

import rego4k.RegoFileName
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.compiler.compiled.CompiledRule
import rego4k.compiler.compiled.RuleNode
import rego4k.values.Str
import java.util.Collections
import java.util.IdentityHashMap
import rego4k.ast.sources.Span
import rego4k.ast.traversals.terms
import rego4k.optins.Rego4kVolatile

/**
 * Finds the rules and the data paths that a path of the data document depends on.
 * [root] is the rule tree of the compiled policy. The compiler resolves each name in a rule to a full ref,
 * so a rule refers to other rules and to the data only with refs that start with `data`.
 *
 * ```rego
 * package authz
 *
 * import data.roles
 *
 * allow if is_admin                         # reach(["authz", "allow"]) reaches this rule.
 * is_admin if input.user in roles.admins    # `is_admin` is data.authz.is_admin, and `roles.admins` is data.roles.admins.
 * deny if input.blocked                     # Nothing refers to data.authz.deny, so it is not reachable.
 * ```
 *
 * The result is conservative. If a ref has a part that is not a constant string, for example `data.roles[x]`,
 * the result includes all of `data.roles`. A bare `data` includes the whole data document.
 */
@Rego4kVolatile class Reachability(private val root: RuleNode) {
    /** The reachable rules. */
    val rules: MutableSet<CompiledRule> = Collections.newSetFromMap(IdentityHashMap())

    /** The reachable paths of the data document. The data at a path and below it is reachable. */
    val dataPaths = mutableSetOf<List<String>>()

    /**
     * Reaches [path] and all that it depends on:
     * - the rules at each node from the root to [path], because a rule at a node above [path] can define [path]
     *   (for example `p[x] := ...` at `p` defines `p.a`);
     * - all the rules below [path], because the value of [path] includes them.
     *
     * A depth-first walk with a stack of iterators visits the rules, not a recursion. Thus a long chain of rules does not
     * overflow the stack.
     */
    fun reach(path: List<String>) {
        if (!dataPaths.add(path)) return
        val stack = ArrayDeque(listOf(rulesOf(path).iterator()))
        while (stack.isNotEmpty()) {
            val next = stack.last()
            if (!next.hasNext()) stack.removeLast()
            else next.next().let { rule -> if (rules.add(rule)) stack.addLast(reachedBy(rule).iterator()) }
        }
    }

    /** The spans of the reachable rules, by the module that holds them. */
    fun keptSpans(): Map<RegoFileName, Set<Span>> = rules.map { it.rule }
        .groupBy { RegoFileName(it.location!!.file) }.mapValues { (_, rules) -> rules.mapNotNull { it.span }.toSet() }

    /** True if a rule can define [path]: a rule at a node from the root to [path], or a rule below [path]. */
    fun hasRules(path: List<String>): Boolean {
        var node = root
        for (name in path) {
            if (node.rules.isNotEmpty()) return true
            node = node.children[name] ?: return false
        }
        return hasRulesBelow(node)
    }

    private fun hasRulesBelow(node: RuleNode): Boolean = node.rules.isNotEmpty() || node.children.values.any { hasRulesBelow(it) }

    /**
     * The rules that [path] depends on directly (see [reach]): the rules at each node from the root to [path], and all
     * the rules below [path]. It does not follow the refs of the rules.
     */
    fun rulesOf(path: List<String>): Sequence<CompiledRule> = sequence {
        var node = root
        for (name in path) {
            yieldAll(node.rules)
            node = node.children[name] ?: return@sequence
        }
        yieldAll(rulesBelow(node))
    }

    private fun rulesBelow(node: RuleNode): Sequence<CompiledRule> = sequence {
        yieldAll(node.rules)
        node.children.values.forEach { yieldAll(rulesBelow(it)) }
    }

    /**
     * The rules that the data paths of [rule] depend on, for each path that no rule reached before. The resolved `data`
     * refs of the rule give its data paths.
     */
    private fun reachedBy(rule: CompiledRule): Sequence<CompiledRule> = sequence {
        // A ref comes before its head in terms(). Thus a `data` var that is not the head of a ref is a bare `data`.
        val refHeads: MutableSet<Term> = Collections.newSetFromMap(IdentityHashMap())
        for (term in rule.resolvedTerms()) {
            val path = if (term is Ref && term.head == DATA) {
                refHeads += term.head
                term.path.takeWhile { (it as? Scalar)?.value is Str }.map { ((it as Scalar).value as Str).value }
            } else if (term == DATA && term !in refHeads) emptyList() else continue
            if (dataPaths.add(path)) yieldAll(rulesOf(path))
        }
    }

    private companion object {
        val DATA = Var("data")
    }
}

/** Each term of the resolved rule, at each depth. A rule with `else` branches has each branch resolved separately (see [CompiledRule.elseChain]). */
@Rego4kVolatile fun CompiledRule.resolvedTerms(): Sequence<Term> = elseChain.ifEmpty { listOf(rule) }.asSequence().flatMap { it.terms() }
