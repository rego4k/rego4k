package rego4k.partial.saves

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.ArrayCompr
import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.Call
import rego4k.ast.terms.ObjectCompr
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.SetCompr
import rego4k.ast.terms.SetTerm
import rego4k.ast.terms.TemplateString
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.partial.bindings.Bindings
import rego4k.partial.forms.OpaNode
import rego4k.partial.forms.OpaRule
import rego4k.partial.terms.terms

/**
 * The check of OPA's `saveRequired`: true if a node gives saved expressions when the partial evaluator evaluates it,
 * because it depends on an unknown, on a `with` modifier, on a builtin that OPA does not evaluate during partial
 * evaluation, or on a rule that does. If the [inlining] control permits the nondeterministic builtins, a call of one
 * of these builtins does not need a save. Without saves, the evaluator evaluates the node as in a normal evaluation.
 */
class SaveRequired(private val tree: OpaNode, private val saveSet: SaveSet, private val inlining: InliningControl) {

    fun expr(e: Expr, b: Bindings, rec: Boolean): Boolean {
        if (e.with.isNotEmpty() || (!inlining.nondeterministicBuiltins && ignoredCall(e))) return true
        return when (val k = e.kind) {
            is TermExpr -> term(k.term, b, rec)
            is Not -> expr(k.expr, b, rec)
            is Every -> listOfNotNull(k.key, k.value, k.domain).any { term(it, b, rec) } || body(k.body, b, rec)
            is Block -> body(k.body, b, rec)
            is Logic -> expr(k.left, b, rec) || expr(k.right, b, rec)
            is SomeDecl -> k.vars.any { term(it, b, rec) }
            is SomeIn -> listOfNotNull(k.key, k.value, k.collection).any { term(it, b, rec) }
        }
    }

    fun body(body: Body, b: Bindings, rec: Boolean): Boolean = body.any { expr(it, b, rec) }

    fun term(t: Term, b: Bindings, rec: Boolean): Boolean = when (t) {
        is Var -> !rec && saveSet.containsRecursive(t, b)
        is Scalar, is TemplateString -> false
        is Ref -> ref(t, b, rec) || t.terms().any { term(it, b, rec) }
        is Call -> term(t.op, b, rec) || t.args.any { term(it, b, rec) }
        is ArrayTerm -> t.items.any { term(it, b, rec) }
        is SetTerm -> t.items.any { term(it, b, rec) }
        is ObjectTerm -> t.entries.any { (k, v) -> term(k, b, rec) || term(v, b, rec) }
        is ArrayCompr -> term(t.head, b, rec) || body(t.body, b, rec)
        is SetCompr -> term(t.head, b, rec) || body(t.body, b, rec)
        is ObjectCompr -> term(t.key, b, rec) || term(t.value, b, rec) || body(t.body, b, rec)
    }

    /** True if the [rule] (its head, its body and its `else` branches) gives saves. Its vars are not of the call site. */
    fun rule(rule: OpaRule, b: Bindings): Boolean {
        val head = rule.ref.drop(1) + listOfNotNull(rule.key, rule.value) + rule.args.orEmpty()
        return head.any { term(it, b, true) } || body(rule.body, b, true) || rule.elses.any { rule(it, b) }
    }

    /** The check of a ref: an unknown can be below it, inlining is disabled for it, or a rule that it can read gives saves. */
    private fun ref(r: Ref, b: Bindings, rec: Boolean): Boolean {
        val terms = r.terms()
        if (saveSet.containsOverlapping(r, b) || inlining.disabled(constantPrefix(terms), true)) return true
        val lookup = if (rec) terms else terms.mapIndexed { i, t -> if (i > 0 && t is Var) b.plug(t).takeIf { it is Scalar && it.value.sortOrder <= 3 } ?: t else t }
        if ((lookup[0] as? Var)?.name != "data") return false
        return anyRule(tree, lookup, 1) { rule(it, b) }
    }

    /** True if [f] holds for a rule that [ref] can read below [node], from the position [i] (OPA's `anyRuleFromTree`). */
    private fun anyRule(node: OpaNode, ref: List<Term>, i: Int, f: (OpaRule) -> Boolean): Boolean {
        if (i >= ref.size) return descendants(node, f)
        val key = ref[i]
        if (key is Scalar) {
            val child = node.child(key.value) ?: return false
            return child.all.any(f) || anyRule(child, ref, i + 1, f)
        }
        return node.children.values.any { child -> child.all.any(f) || anyRule(child, ref, i + 1, f) }
    }

    /** True if [f] holds for a rule below [node]. */
    private fun descendants(node: OpaNode, f: (OpaRule) -> Boolean): Boolean =
        node.children.values.any { child -> child.all.any(f) || descendants(child, f) }

    /** True if [e] calls a builtin that OPA never evaluates during partial evaluation (`IgnoreDuringPartialEval`). */
    private fun ignoredCall(e: Expr): Boolean {
        val call = (e.kind as? TermExpr)?.term as? Call ?: return false
        return call.opName in IGNORED
    }

    private companion object {
        /** The builtins of OPA's `IgnoreDuringPartialEval`, and the other nondeterministic builtins. */
        val IGNORED = setOf(
            "rand.intn", "uuid.rfc4122", "io.jwt.decode_verify", "io.jwt.encode_sign_raw", "io.jwt.encode_sign",
            "time.now_ns", "http.send", "opa.runtime", "net.lookup_ip_addr", "json.verify_schema", "json.match_schema",
        )

        /** The prefix of [ref] up to its first term that is not constant (OPA's `ConstantPrefix`). */
        fun constantPrefix(ref: List<Term>): List<Term> {
            val n = ref.drop(1).takeWhile { it is Scalar }.size
            return ref.take(n + 1)
        }
    }
}
