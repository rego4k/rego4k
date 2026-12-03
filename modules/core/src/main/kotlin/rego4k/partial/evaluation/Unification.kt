package rego4k.partial.evaluation

import rego4k.ast.Expr
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.ArrayCompr
import rego4k.ast.terms.ObjectCompr
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.SetCompr
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.errors.RegoException
import rego4k.partial.bindings.Bindings
import rego4k.partial.terms.arrayItems
import rego4k.partial.terms.arrayOf
import rego4k.partial.terms.isComprehension
import rego4k.partial.terms.isGround
import rego4k.partial.terms.objectEntries
import rego4k.partial.terms.objectOf
import rego4k.partial.terms.setItems
import rego4k.partial.terms.setOf
import rego4k.partial.terms.terms
import rego4k.partial.terms.termVars

// The unification of the partial evaluator (OPA's `biunify`). A term that is in the save set is not evaluated: the
// evaluator saves the unification.

fun Eval.unify(a: Term, b: Term, iter: Iter) = biunify(a, b, bindings, bindings, iter)

fun Eval.biunify(a0: Term, b0: Term, b10: Bindings, b20: Bindings, iter: Iter) {
    val (a, b1) = b10.apply(a0)
    val (b, b2) = b20.apply(b0)
    when {
        a is Var || a is Ref || isComprehension(a) -> biunifyValues(a, b, b1, b2, iter)
        setItems(a) != null -> biunifyValues(a, b, b1, b2, iter)
        arrayItems(a) != null -> when {
            b is Var || b is Ref || b is ArrayCompr -> biunifyValues(a, b, b1, b2, iter)
            arrayItems(b) != null -> {
                val x = arrayItems(a)!!
                val y = arrayItems(b)!!
                if (x.size == y.size) biunifyTerms(x, y, b1, b2, 0, iter)
            }
        }
        objectEntries(a) != null -> when {
            b is Var || b is Ref || b is ObjectCompr -> biunifyValues(a, b, b1, b2, iter)
            objectEntries(b) != null -> biunifyObjects(a, b, b1, b2, iter)
        }
        a is Scalar -> when {
            b is Scalar -> if (a == b) iter()
            b is Var || b is Ref -> biunifyValues(a, b, b1, b2, iter)
        }
    }
}

/** Unifies the items of [a] and [b] from the index [i]. */
fun Eval.biunifyTerms(a: List<Term>, b: List<Term>, b1: Bindings, b2: Bindings, i: Int, iter: Iter) {
    if (a.size != b.size) return
    if (i == a.size) return iter()
    biunify(a[i], b[i], b1, b2) { biunifyTerms(a, b, b1, b2, i + 1, iter) }
}

/** Unifies two objects: the keys (plugged) must be the same, and the values unify. */
private fun Eval.biunifyObjects(a: Term, b: Term, b1: Bindings, b2: Bindings, iter: Iter) {
    val x = objectEntries(a)!!.map { (k, v) -> (if (isGround(k)) k else b1.plug(k)) to v }
    val y = objectEntries(b)!!.map { (k, v) -> (if (isGround(k)) k else b2.plug(k)) to v }
    if (x.size != y.size) return
    fun rec(i: Int) {
        if (i == x.size) return iter()
        val other = y.firstOrNull { it.first == x[i].first } ?: return
        biunify(x[i].second, other.second, b1, b2) { rec(i + 1) }
    }
    rec(0)
}

/** Unifies two terms of which at least one can bind or be evaluated (OPA's `biunifyValues`). */
fun Eval.biunifyValues(a: Term, b: Term, b1: Bindings, b2: Bindings, iter: Iter) {
    val saveA = if (setItems(a) != null) s.saveSet.containsRecursive(a, b1) else s.saveSet.contains(a, b1)
    if (!saveA && a is Ref) return biunifyRef(a, b, b1, b2, iter)
    val saveB = if (setItems(b) != null) s.saveSet.containsRecursive(b, b2) else s.saveSet.contains(b, b2)
    if (!saveB && b is Ref) return biunifyRef(b, a, b2, b1, iter)
    if (saveA || saveB) return saveUnify(a, b, b1, b2, iter)
    if (isComprehension(a)) return biunifyComprehension(a, b, b1, b2, false, iter)
    if (isComprehension(b)) return biunifyComprehension(b, a, b2, b1, true, iter)
    when {
        a is Var && b is Var && b1 === b2 && a == b -> iter()
        a is Var -> {
            val undo = b1.bind(a, b, b2)
            try { iter() } finally { undo() }
        }
        b is Var -> {
            val undo = b2.bind(b, a, b1)
            try { iter() } finally { undo() }
        }
        setItems(a) != null -> if (b1.plug(a) == b2.plug(b)) iter()
        a == b -> iter()
    }
}

/** Unifies the ref [a] with [b]: a ref into `data` walks the rule tree, and another ref walks its term. */
fun Eval.biunifyRef(a: Ref, b: Term, b1: Bindings, b2: Bindings, iter: Iter) {
    val ref = a.terms()
    val head = a.head
    if (head is Var && head.name == "data") return EvalTree(this, ref, 1, ref.toMutableList(), b1, b, b2, s.tree).eval(iter)
    val (term, termBindings) = if (head is Var && head.name == "input") (input ?: return) to b1 else {
        val applied = b1.apply(head)
        if (applied.first === head) return
        applied
    }
    EvalTerm(this, ref, 1, b1, term, termBindings, b, b2).eval(iter)
}

/** Unifies the comprehension [a] with [b]: a comprehension with an unknown is saved, and another one is evaluated. */
private fun Eval.biunifyComprehension(a: Term, b: Term, b1: Bindings, b2: Bindings, swap: Boolean, iter: Iter) {
    if (unknown(a, b1)) {
        val cpyA = amendComprehension(a, b1)
        val other = if (isComprehension(b)) amendComprehension(b, b2) else b
        return if (!swap) saveUnify(cpyA, other, b1, b2, iter) else saveUnify(other, cpyA, b2, b1, iter)
    }
    val value = when (a) {
        is ArrayCompr -> {
            val items = ArrayList<Term>()
            closure(a.body).run { child -> items += child.bindings.plug(a.head) }
            arrayOf(items)
        }
        is SetCompr -> {
            val items = ArrayList<Term>()
            closure(a.body).run { child -> items += child.bindings.plug(a.head) }
            setOf(items)
        }
        is ObjectCompr -> {
            val entries = LinkedHashMap<Term, Term>()
            closure(a.body).run { child ->
                val key = child.bindings.plug(a.key)
                val value = child.bindings.plug(a.value)
                val existing = entries[key]
                if (existing != null && existing != value) throw RegoException.conflict(a.key.location, "object keys must be unique")
                entries[key] = value
            }
            objectOf(entries.map { it.key to it.value })
        }
        else -> return
    }
    biunify(value, b, b1, b2, iter)
}

/**
 * The comprehension [a] with an expression `v = t` in its body for each var `v` of [a] that [b1] binds, and with its
 * vars namespaced (OPA's `amendComprehension`). Thus the saved comprehension keeps the values of its outer vars.
 */
fun Eval.amendComprehension(a: Term, b1: Bindings): Term {
    val vars = termVars(a)
    val extra = ArrayList<Expr>()
    b1.forEach(caller.bindings) { k, v -> if (k in vars) extra += Expr(TermExpr(eq(k, v))) }
    val amended = when (a) {
        is ArrayCompr -> a.copy(body = a.body + extra)
        is SetCompr -> a.copy(body = a.body + extra)
        is ObjectCompr -> a.copy(body = a.body + extra)
        else -> a
    }
    return b1.namespace(amended, caller.bindings)
}
