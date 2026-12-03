package rego4k.partial

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Call
import rego4k.ast.terms.Term
import rego4k.partial.saves.SupportRule
import rego4k.partial.terms.compareLists
import rego4k.partial.terms.compareTerms

// OPA's orders of expressions and rules (`Expr.Compare` and `Rule.Compare`). OPA sorts the bindings of a residual query
// and the rules of a support module in these orders.

/** Compares two expressions at the same index of their bodies, as OPA's `Expr.Compare`. */
fun compareExprs(a: Expr, b: Expr): Int {
    rank(a).compareTo(rank(b)).let { if (it != 0) return it }
    (a.kind is Not).compareTo(b.kind is Not).let { if (it != 0) return it }
    return compareLists(terms(a), terms(b))
}

/** OPA's `Expr.sortOrder`: a term, a call, `every`. A negated expression has the order of its expression. */
private fun rank(e: Expr): Int = when (val k = e.kind) {
    is Not -> rank(k.expr)
    is TermExpr -> if (k.term is Call) 2 else 1
    is Every -> 3
    else -> 4
}

/** The terms of [e] that OPA compares: the operator and the args of a call, or the term. */
private fun terms(e: Expr): List<Term> = when (val k = e.kind) {
    is Not -> terms(k.expr)
    is TermExpr -> (k.term as? Call)?.let { listOf<Term>(it.op) + it.args } ?: listOf(k.term)
    is Every -> listOfNotNull(k.key, k.value, k.domain)
    else -> emptyList()
}

/** Compares two bodies expression by expression, then by their sizes, as OPA's `Body.Compare`. */
private fun compareBodies(a: Body, b: Body): Int {
    for (i in 0 until minOf(a.size, b.size)) compareExprs(a[i], b[i]).let { if (it != 0) return it }
    return a.size.compareTo(b.size)
}

/** Compares two support rules, as OPA's `Rule.Compare`: the args, the ref, the name, the key and the value of the head, then the default flag and the body. */
fun compareRules(a: SupportRule, b: SupportRule): Int {
    compareLists(a.args.orEmpty(), b.args.orEmpty()).let { if (it != 0) return it }
    compareLists(a.ref, b.ref).let { if (it != 0) return it }
    (a.name ?: "").compareTo(b.name ?: "").let { if (it != 0) return it }
    compareOptional(a.key, b.key).let { if (it != 0) return it }
    compareOptional(a.value, b.value).let { if (it != 0) return it }
    a.isDefault.compareTo(b.isDefault).let { if (it != 0) return it }
    return compareBodies(a.body, b.body)
}

/** Compares two terms that can be absent: an absent term comes first. */
private fun compareOptional(a: Term?, b: Term?): Int = when {
    a == null && b == null -> 0
    a == null -> -1
    b == null -> 1
    else -> compareTerms(a, b)
}
