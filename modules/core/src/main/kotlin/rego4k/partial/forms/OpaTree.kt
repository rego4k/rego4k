package rego4k.partial.forms

import rego4k.ast.Expr
import rego4k.ast.Rule
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.RuleKind
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.compiler.compiled.CompiledPolicy
import rego4k.compiler.compiled.CompiledRule
import rego4k.compiler.compiled.RuleNode
import rego4k.evaluator.rules.indexes.OpaRewrites
import rego4k.values.Str
import rego4k.values.Value
import rego4k.partial.terms.bodyVars
import rego4k.partial.terms.termVars
import java.util.TreeMap

/**
 * A node of OPA's rule tree (`ast.TreeNode`) with the rules in OPA's form: the [rules] at the path of the node (each
 * with its `else` branches), the [default] rule, and the [children] in the order of their keys.
 */
class OpaNode {
    val rules = ArrayList<OpaRule>()
    var default: OpaRule? = null
    val children = TreeMap<Value, OpaNode>()

    /** The rules of the node and the default rule. */
    val all: List<OpaRule> get() = rules + listOfNotNull(default)

    /**
     * The rules of OPA's rule index of the node: the [rules], and if one of them has a var in its ref, also the rules
     * of the nodes below, so that one index has all the rules of the extent of a general ref.
     */
    val indexed: List<OpaRule> by lazy { if (rules.all { it.groundRef }) rules else rules + children.values.flatMap { it.below() } }

    /** The rules of this node and of the nodes below it, depth first. */
    private fun below(): List<OpaRule> = rules + children.values.flatMap { it.below() }

    /** The kind of the rules of the index of the node. */
    val kind: RuleKind? get() = (indexed + listOfNotNull(default)).firstOrNull()?.kind

    /** True if no rule of the index has a var in the ref of its head (OPA's `IndexResult.OnlyGroundRefs`). */
    val onlyGroundRefs: Boolean get() = (indexed + listOfNotNull(default)).all { it.groundRef }

    /** The child at the key [key], or null. */
    fun child(key: Value): OpaNode? = children[key]

    companion object {
        /** The state of the OPA forms of the rules of one policy. */
        private class Forms(val names: OpaNames, val rewrites: OpaRewrites, val arity: (String) -> Int?)

        /** The rule tree of [policy] in OPA's form. [arity] gives the number of args of a function or a builtin. */
        fun of(policy: CompiledPolicy, arity: (String) -> Int?): OpaNode {
            val names = OpaNames("__local", usedNames(policy.root))
            val rewrites = OpaRewrites(module = true, nested = true)
            return node(policy.root, emptyList(), emptyList(), Forms(names, rewrites, arity))
        }

        /** The names of the vars of the rules of the tree at [node]. */
        private fun usedNames(node: RuleNode): Set<String> {
            val out = HashSet<String>()
            for (rule in node.rules) for (branch in rule.elseChain.ifEmpty { listOf(rule.rule) }) {
                (branch as? Rule.Defined)?.body?.let { bodyVars(it).mapTo(out) { v -> v.name } }
                listOfNotNull(branch.head.ref, branch.head.key, branch.head.value).plus(branch.head.args.orEmpty()).forEach { t -> termVars(t).mapTo(out) { v -> v.name } }
            }
            node.children.values.forEach { out += usedNames(it) }
            return out
        }

        /** The OPA node of [node] at [path], whose deepest package above it is [pkg]. */
        private fun node(node: RuleNode, path: List<String>, pkg: List<String>, forms: Forms): OpaNode {
            val result = OpaNode()
            for (rule in node.rules) {
                val opa = rule(rule, pkg, forms)
                // OPA's rule tree has a node for each ground key of the ref, also for a key that is not a string.
                val keys = opa.ref.drop(path.size + 1).takeWhile { it is Scalar }.map { (it as Scalar).value }
                val at = keys.fold(result) { n, k -> n.children.getOrPut(k) { OpaNode() } }
                if (opa.isDefault) at.default = opa else at.rules += opa
            }
            val below = if (node.isPackage) path else pkg
            for ((name, child) in node.children) result.children[Str(name)] = node(child, path + name, below, forms)
            return result
        }

        /** The OPA form of [rule], with its `else` branches, in the package [pkg]. */
        private fun rule(rule: CompiledRule, pkg: List<String>, forms: Forms): OpaRule {
            val chain: List<Rule> = rule.elseChain.ifEmpty { listOf(rule.rule) }
            val form = OpaForm(forms.rewrites, forms.names.renames(chain.map { (it as? Rule.Defined)?.body.orEmpty() }, chain.flatMap { it.head.args.orEmpty() }), forms.arity)
            val pkgRef = listOf<Term>(Var("data")) + pkg.map { Scalar(Str(it)) }
            val branches = chain.map { branch ->
                val head = branch.head
                val moved = ArrayList<Expr>()
                val ref = listOf<Term>(Var("data")) + head.ref.path.map { form.headTerm(it, moved) }
                val kind = rule.kind
                OpaRule(
                    ref, pkgRef, kind,
                    key = head.key?.let { form.headTerm(it, moved) },
                    value = head.value?.let { form.headTerm(it, moved) } ?: if (kind == RuleKind.MULTI) null else OpaRule.TRUE,
                    args = head.args?.map(form::term),
                    body = form.headBody((branch as? Rule.Defined)?.body.orEmpty(), moved).ifEmpty { listOf(Expr(TermExpr(OpaRule.TRUE))) },
                    isDefault = branch is Rule.Default,
                    elses = emptyList(),
                )
            }
            val first = branches.first()
            return OpaRule(first.ref, first.pkg, first.kind, first.key, first.value, first.args, first.body, first.isDefault, branches.drop(1))
        }
    }
}
