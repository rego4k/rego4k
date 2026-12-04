package rego4k.partial.evaluation

import rego4k.ast.RuleKind
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.errors.RegoException
import rego4k.partial.bindings.Bindings
import rego4k.partial.copypropagation.CopyPropagator
import rego4k.partial.forms.OpaNode
import rego4k.partial.forms.OpaRule
import rego4k.partial.saves.SaveStack
import rego4k.partial.saves.Support
import rego4k.partial.saves.SupportRule
import rego4k.partial.terms.isConstant
import rego4k.partial.terms.isGround
import rego4k.partial.terms.objectOf
import rego4k.partial.terms.refOf
import rego4k.partial.terms.setOf
import rego4k.partial.terms.termVars
import rego4k.values.Obj
import rego4k.values.SetV

/**
 * The evaluation of a ref to the rules of a [node] (OPA's `evalVirtual`). [pos] is the position of the node in [ref].
 * A rule with `else` and an unknown in the ref is saved as it is.
 */
class EvalVirtual(
    private val e: Eval,
    private val ref: List<Term>,
    private val plugged: MutableList<Term>,
    private val pos: Int,
    private val bindings: Bindings,
    private val rterm: Term,
    private val rbindings: Bindings,
    private val node: OpaNode,
) {
    fun eval(iter: Iter) {
        if (node.indexed.any { it.elses.isNotEmpty() } && e.unknownRef(ref, bindings)) {
            return e.saveUnify(refOf(ref), rterm, bindings, rbindings, iter)
        }
        when {
            node.kind == RuleKind.MULTI -> partial(if (node.onlyGroundRefs) Scalar(SetV.EMPTY) else Scalar(Obj.EMPTY)).eval(iter)
            node.onlyGroundRefs -> EvalVirtualComplete(e, ref, plugged, pos, bindings, rterm, rbindings, node).eval(iter)
            else -> partial(Scalar(Obj.EMPTY)).eval(iter)
        }
    }

    private fun partial(empty: Term) = EvalVirtualPartial(e, ref, plugged, pos, bindings, rterm, rbindings, node, empty)
}

/** The value of a ref into a set or an object that `contains` rules or rules with a var in their ref give (OPA's `evalVirtualPartial`). */
private class EvalVirtualPartial(
    private val e: Eval,
    private val ref: List<Term>,
    private val plugged: MutableList<Term>,
    private val pos: Int,
    private val bindings: Bindings,
    private val rterm: Term,
    private val rbindings: Bindings,
    private val node: OpaNode,
    private val empty: Term,
) {
    private val rules get() = node.indexed

    fun eval(iter: Iter) {
        val unknown = e.unknownRef(ref.take(pos + 1), bindings)
        if (ref.size == pos + 1) {
            return if (unknown) partialEvalSupport(iter) else evalAllRules(iter)
        }
        if ((unknown && e.s.inlining.shallow) || e.s.inlining.disabled(ref.take(pos + 1), false)) return partialEvalSupport(iter)
        evalEachRule(iter, unknown)
    }

    private fun evalEachRule(iter: Iter, unknown: Boolean) {
        if (node.all.isEmpty()) return
        val m = maxRefLength(ref.size)
        if (m > pos + 1 && e.unknownRef(ref.subList(pos + 1, m), bindings)) {
            for (rule in rules) evalOneRulePostUnify(iter, rule)
            return
        }
        val doc = Document(empty)
        for (rule in rules) evalOneRulePreUnify(iter, rule, doc, unknown)
        if (!unknown) EvalTerm(e, ref, pos + 1, bindings, doc.term(), bindings, rterm, rbindings).eval(iter)
    }

    /** The largest length of the refs of the rules, up to [ceil]. A `contains` rule counts its key too. */
    private fun maxRefLength(ceil: Int): Int {
        var l = 0
        for (r in rules) {
            val rl = r.ref.size + if (r.kind == RuleKind.MULTI) 1 else 0
            if (rl >= ceil) return ceil
            if (rl > l) l = rl
        }
        return l
    }

    private fun evalAllRules(iter: Iter) {
        val doc = Document(empty)
        for (rule in rules) {
            val child = e.child(rule.body)
            child.run { doc.reduce(rule, it.bindings, pos) }
        }
        e.biunify(doc.term(), rterm, bindings, rbindings, iter)
    }

    private fun evalOneRulePreUnify(iter: Iter, rule: OpaRule, doc: Document, unknown: Boolean) {
        val child = e.child(rule.body)
        e.biunifyRuleHead(pos + 1, ref, rule, bindings, child.bindings) {
            child.run {
                if (unknown) {
                    evalTerm(iter, valueTerm(rule, child))
                } else {
                    doc.reduce(rule, child.bindings, pos)
                }
            }
        }
    }

    private fun evalOneRulePostUnify(iter: Iter, rule: OpaRule) {
        val child = e.child(rule.body)
        child.run { next ->
            e.biunifyRuleHead(pos + 1, ref, rule, bindings, next.bindings) { evalTerm(iter, valueTerm(rule, next)) }
        }
    }

    /** The value of [rule] in its objects, as a term in the binding list of [child]. */
    private fun valueTerm(rule: OpaRule, child: Eval): Pair<Term, Bindings> {
        var (term, termBindings) = child.bindings.apply(rule.valueOrKey)
        if (rule.kind == RuleKind.MULTI) term = setOf(listOf(term))
        for (key in rule.ref.drop(pos + 1).asReversed()) term = objectOf(listOf(key to term))
        return term to termBindings
    }

    private fun evalTerm(iter: Iter, value: Pair<Term, Bindings>) =
        EvalTerm(e, ref, pos + 1, bindings, value.first, value.second, rterm, rbindings).eval(iter)

    private fun partialEvalSupport(iter: Iter) {
        val path = e.namespaceRef(plugged.take(pos + 1))
        var term: Term = refOf(e.namespaceRef(ref))
        var defined = false
        if (e.s.support.exists(path)) {
            defined = true
        } else {
            for (rule in rules) if (partialEvalSupportRule(rule)) defined = true
        }
        if (!defined) {
            if (ref.size != pos + 1) return
            term = empty
        }
        e.saveUnify(term, rterm, bindings, rbindings, iter)
    }

    private fun partialEvalSupportRule(rule: OpaRule): Boolean {
        val child = e.child(rule.body)
        e.s.saveStack.pushQuery(emptyList())
        var defined = false
        try {
            child.run {
                defined = true
                val current = e.s.saveStack.popQuery()
                var body = SaveStack.plug(current, e.caller.bindings)
                if (e.s.passesTypeCheck(body)) {
                    val value = rule.value?.let { child.bindings.plugNamespaced(it, e.caller.bindings) }
                    val full = e.namespaceRef(rule.ref).mapIndexed { i, t -> if (i == 0) t else child.bindings.plugNamespaced(t, e.caller.bindings) }
                    val (pkg, ruleRef) = Support.split(full)
                    val key = when {
                        rule.kind == RuleKind.MULTI && rule.key != null -> child.bindings.plugNamespaced(rule.key, e.caller.bindings)
                        rule.kind == RuleKind.SINGLE && ruleRef.size == 2 -> ruleRef.last()
                        else -> null
                    }
                    val name = if (ruleRef.size == 1 || (ruleRef.size == 2 && rule.kind == RuleKind.SINGLE)) (ruleRef[0] as Var).name else null
                    if (!e.s.inlining.shallow) {
                        body = CopyPropagator(headVars(ruleRef, null, key, value), e.s.arity, ensureNonEmptyBody = true).apply(body)
                    }
                    e.s.support.insertByPkg(pkg, SupportRule(name, ruleRef, null, key, value, body, rule.isDefault))
                }
                e.s.saveStack.pushQuery(current)
            }
        } finally {
            e.s.saveStack.popQuery()
        }
        return defined
    }
}

/** The value of a ref to complete rules (OPA's `evalVirtualComplete`). */
private class EvalVirtualComplete(
    private val e: Eval,
    private val ref: List<Term>,
    private val plugged: MutableList<Term>,
    private val pos: Int,
    private val bindings: Bindings,
    private val rterm: Term,
    private val rbindings: Bindings,
    private val node: OpaNode,
) {
    private val rules get() = node.indexed
    private val default get() = node.default

    fun eval(iter: Iter) {
        if (node.all.isEmpty()) return
        if (node.all.first().args?.isNotEmpty() == true) return
        if (!unknownCandidates()) return evalValue(iter)
        var generateSupport = false
        default?.let { d ->
            val r = rbindings.plug(rterm)
            generateSupport = !isConstant(r) || d.value == r
        }
        if (generateSupport || e.s.inlining.shallow || e.s.inlining.disabled(plugged.take(pos + 1), false)) return partialEvalSupport(iter)
        partialEval(iter)
    }

    private fun unknownCandidates(): Boolean {
        val r = refOf(ref)
        if (!isGround(r) || (ref.size > 1 && ref[1] == SYSTEM)) return e.unknownRef(ref, bindings)
        if (e.s.saveSet.containsOverlapping(r, bindings) || e.s.inlining.disabled(ref.takeWhile { it is Scalar || it == ref[0] }, true)) return true
        return node.all.any { e.s.saveRequired.rule(it, bindings) }
    }

    private fun evalValue(iter: Iter) {
        var prev: Term? = null
        for (rule in rules) {
            var next = evalValueRule(iter, rule, prev)
            if (next == null) {
                for (branch in rule.elses) {
                    next = evalValueRule(iter, branch, prev)
                    if (next != null) break
                }
            }
            if (next != null) prev = next
        }
        val d = default
        if (d != null && prev == null) evalValueRule(iter, d, null)
    }

    private fun evalValueRule(iter: Iter, rule: OpaRule, previous: Term?): Term? {
        var prev = previous
        var result: Term? = null
        val child = e.child(rule.body)
        child.run {
            val value = child.bindings.plug(rule.value!!)
            result = value
            val p = prev
            if (p != null) {
                if (p != value) throw RegoException.conflict(null, "complete rules must not produce multiple outputs")
                return@run
            }
            prev = value
            val (term, termBindings) = child.bindings.apply(rule.value)
            EvalTerm(e, ref, pos + 1, bindings, term, termBindings, rterm, rbindings).eval(iter)
        }
        return result
    }

    private fun partialEval(iter: Iter) {
        for (rule in rules) {
            val child = e.child(rule.body)
            child.run {
                val (term, termBindings) = child.bindings.apply(rule.value!!)
                EvalTerm(e, ref, pos + 1, bindings, term, termBindings, rterm, rbindings).eval(iter)
            }
        }
    }

    private fun partialEvalSupport(iter: Iter) {
        val original = plugged.take(pos + 1)
        val namespaced = e.namespaceRef(original)
        var defined = false
        if (e.s.support.exists(namespaced)) {
            defined = true
        } else {
            for (rule in node.all) {
                val ruleRef = listOf<Term>(Var(((original[rule.pkg.size] as Scalar).value as rego4k.values.Str).value)) + original.drop(rule.pkg.size + 1)
                val pkg = namespaced.take(namespaced.size - ruleRef.size)
                if (partialEvalSupportRule(rule, pkg, ruleRef)) defined = true
            }
        }
        if (!defined) return
        e.saveUnify(refOf(e.namespaceRef(ref)), rterm, bindings, rbindings, iter)
    }

    private fun partialEvalSupportRule(rule: OpaRule, pkg: List<Term>, ruleRef: List<Term>): Boolean {
        val child = e.child(rule.body)
        e.s.saveStack.pushQuery(emptyList())
        var defined = false
        try {
            child.run {
                defined = true
                val current = e.s.saveStack.popQuery()
                var body = SaveStack.plug(current, e.caller.bindings)
                if (e.s.passesTypeCheck(body)) {
                    val value = child.bindings.plugNamespaced(rule.value!!, e.caller.bindings)
                    if (!e.s.inlining.shallow) {
                        body = CopyPropagator(headVars(ruleRef, null, null, value), e.s.arity, ensureNonEmptyBody = true).apply(body)
                    }
                    val name = if (ruleRef.size == 1) (ruleRef[0] as Var).name else null
                    e.s.support.insertByPkg(pkg, SupportRule(name, ruleRef, null, null, value, body, rule.isDefault))
                }
                e.s.saveStack.pushQuery(current)
            }
        } finally {
            e.s.saveStack.popQuery()
        }
        return defined
    }

    private companion object {
        val SYSTEM = Scalar(rego4k.values.Str("system"))
    }
}

/** The vars of a head (OPA's `Head.Vars`): the vars of its ref after the first term, its args, its key and its value. */
fun headVars(ref: List<Term>, args: List<Term>?, key: Term?, value: Term?): Set<Var> {
    val out = LinkedHashSet<Var>()
    ref.drop(1).forEach { termVars(it, out = out) }
    args?.forEach { termVars(it, out = out) }
    key?.let { termVars(it, out = out) }
    value?.let { termVars(it, out = out) }
    return out
}

/**
 * Unifies the keys of [ref] from [pos] with the ref of the head of [rule], and the key of a `contains` rule with the
 * next key of [ref] (OPA's `biunifyRuleHead`).
 */
fun Eval.biunifyRuleHead(pos: Int, ref: List<Term>, rule: OpaRule, refBindings: Bindings, ruleBindings: Bindings, iter: Iter) {
    fun dynamic(p: Int) {
        if (p >= ref.size || p >= rule.ref.size) {
            if (rule.kind == RuleKind.MULTI && p < ref.size && rule.ref.size <= ref.size) {
                return biunify(ref[p], rule.key ?: rule.ref.last(), refBindings, ruleBindings, iter)
            }
            return iter()
        }
        biunify(ref[p], rule.ref[p], refBindings, ruleBindings) { dynamic(p + 1) }
    }
    dynamic(pos)
}

/**
 * The document of partial rules while the evaluator collects their values (OPA's `reduce`): a set of the keys of
 * `contains` rules, or nested objects of the values of rules with refs.
 */
private class Document(empty: Term) {
    private val isSet = (empty as Scalar).value is SetV
    private val set = ArrayList<Term>()
    private val root = LinkedHashMap<Term, Any>()

    fun reduce(rule: OpaRule, b: Bindings, pos: Int) {
        if (isSet) {
            val key = b.plug(rule.key!!)
            if (key !in set) set += key
            return
        }
        val full = rule.ref
        var obj = root
        for (k in full.subList(pos + 1, full.size - 1)) {
            val key = b.plug(k)
            @Suppress("UNCHECKED_CAST")
            obj = when (val existing = obj[key]) {
                null -> LinkedHashMap<Term, Any>().also { obj[key] = it }
                is LinkedHashMap<*, *> -> existing as LinkedHashMap<Term, Any>
                else -> throw RegoException.conflict(null, "object keys must be unique")
            }
        }
        val leafKey = b.plug(full.last())
        if (rule.kind == RuleKind.SINGLE) {
            val value = b.plug(rule.value!!)
            when (val current = obj[leafKey]) {
                null -> obj[leafKey] = value
                is Term -> if (current != value) throw RegoException.conflict(null, "object keys must be unique")
                else -> throw RegoException.conflict(null, "object keys must be unique")
            }
        } else {
            @Suppress("UNCHECKED_CAST")
            val items = when (val current = obj[leafKey]) {
                null -> ArrayList<Term>().also { obj[leafKey] = it }
                is ArrayList<*> -> current as ArrayList<Term>
                else -> throw RegoException.conflict(null, "object keys must be unique")
            }
            val key = b.plug(rule.key!!)
            if (key !in items) items += key
        }
    }

    fun term(): Term = if (isSet) setOf(set) else term(root)

    private fun term(obj: Map<Term, Any>): Term = objectOf(obj.map { (k, v) ->
        @Suppress("UNCHECKED_CAST")
        k to when (v) {
            is Term -> v
            is ArrayList<*> -> setOf(v as List<Term>)
            else -> term(v as Map<Term, Any>)
        }
    })

}
