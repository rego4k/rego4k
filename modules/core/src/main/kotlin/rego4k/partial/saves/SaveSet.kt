package rego4k.partial.saves

import rego4k.ast.terms.Ref
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.partial.bindings.Bindings
import rego4k.partial.terms.hasPrefix
import rego4k.partial.terms.isGround
import rego4k.partial.terms.termVars
import rego4k.partial.terms.terms

/**
 * The unknowns of a partial evaluation (OPA's `saveSet`): a stack of elements, each with refs rooted at `input` or
 * `data`, and vars of one binding list. The unknowns of the query are the first element. A saved expression pushes the
 * vars that it binds, and pops them when the evaluation backtracks.
 */
class SaveSet(unknowns: List<Term>, bindings: Bindings) {
    private class Element(val refs: List<List<Term>>, val vars: List<Var>, val bindings: Bindings?) {
        fun containsVar(v: Term, b: Bindings?) = b === bindings && v in vars

        fun contains(t: Term, b: Bindings?): Boolean = when (t) {
            is Var -> containsVar(t, b)
            is Ref -> {
                val other = t.terms()
                refs.any { ref -> prefix(ref, other) || prefix(other, ref) } || containsVar(t.head, b)
            }
            else -> false
        }
    }

    private val elements = ArrayList<Element>()

    init {
        push(unknowns, bindings)
    }

    /** Pushes the [terms] (vars and refs) of the binding list [b]. */
    fun push(terms: List<Term>, b: Bindings?) {
        elements += Element(terms.filterIsInstance<Ref>().map { it.terms() }, terms.filterIsInstance<Var>(), b)
    }

    fun pop() {
        elements.removeAt(elements.lastIndex)
    }

    /**
     * True if [t] is in the set. A var is in it with the same binding list. A ref is in it if it has a prefix in the
     * set, or is a prefix of a ref in the set, or if its head is a var in the set. Other terms are never in it.
     */
    fun contains(t: Term, b: Bindings?): Boolean = elements.asReversed().any { it.contains(t, b) }

    /** True if [t] is in the set, or has a var that is bound to a term in the set (OPA's `ContainsRecursive`). */
    fun containsRecursive(t: Term, b: Bindings): Boolean = termVars(t).any { v ->
        val (x, next) = b.apply(v)
        if (x !== v || next !== b) containsRecursive(x, next) else contains(x, next)
    }

    /**
     * True if the ref [t] can refer to an unknown, also through a var in its path: `input[k]` can be `input.x`
     * (OPA's `ContainsOverlapping`). Another term is in the set as for [contains].
     */
    fun containsOverlapping(t: Term, b: Bindings?): Boolean {
        if (t !is Ref) return contains(t, b)
        val other = t.terms()
        return elements.asReversed().any { e -> e.refs.any { mayOverlap(it, other) } || e.containsVar(other[0], b) }
    }

    /** True if an unknown is at [path] or above it: the whole document at [path] is unknown (OPA's `Covers`). */
    fun covers(path: List<Term>): Boolean = elements.any { e -> e.refs.any { prefix(it, path) } }

    /** The ground keys that the unknowns have directly below [prefix] (OPA's `Keys`). */
    fun keys(prefix: List<Term>): List<Term> {
        val keys = ArrayList<Term>()
        for (e in elements.asReversed()) for (ref in e.refs) {
            if (ref.size <= prefix.size || !prefix(prefix, ref)) continue
            val k = ref[prefix.size]
            if (isGround(k) && k !in keys) keys += k
        }
        return keys
    }

    /** The vars of the set, namespaced for [caller] (OPA's `Vars`). */
    fun vars(caller: Bindings): Set<Var> = elements.flatMap { e ->
        e.vars.mapNotNull { v -> (e.bindings?.plugNamespaced(v, caller) ?: v) as? Var }
    }.toSet()

    private companion object {
        /** True if [prefix] is a prefix of [ref]. */
        fun prefix(prefix: List<Term>, ref: List<Term>) = refOf(ref).hasPrefix(prefix)

        fun refOf(terms: List<Term>) = Ref(terms[0], terms.drop(1))

        /** True if the unknown [ref] and [other] can be the same document: two ground keys that differ rule it out. */
        fun mayOverlap(ref: List<Term>, other: List<Term>): Boolean {
            if (ref.isEmpty() || other.isEmpty()) return true
            if (ref[0] != other[0]) return false
            for (i in 1 until minOf(ref.size, other.size)) {
                val x = ref[i]
                val y = other[i]
                if (x != y && isGround(y) && isGround(x)) return false
            }
            return true
        }
    }
}
