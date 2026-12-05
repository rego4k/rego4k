package rego4k.partial.saves

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.exprkinds.ExprKind
import rego4k.ast.exprkinds.Not
import rego4k.ast.With
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Call
import rego4k.ast.terms.Scalar
import rego4k.partial.bindings.Bindings
import rego4k.values.Bool

/**
 * A saved expression: the [expr] and the binding lists of its terms. An equality plugs its left side with [b1] and
 * its right side with [b2]. Each other expression plugs its terms with [b1]. An expression without binding lists is
 * plugged already.
 */
class Saved(val expr: Expr, val b1: Bindings?, val b2: Bindings?) {
    /**
     * The expression with its terms plugged and namespaced for [caller] (OPA's `saveStackElem.Plug`). A `not` of one
     * term is OPA's negated expression, so its terms are plugged too.
     */
    fun plug(caller: Bindings): Expr {
        if (b1 == null && b2 == null) return expr
        return expr.copy(kind = plugKind(expr, caller), with = expr.with.map { With(it.target, b1!!.plugNamespaced(it.value, caller)) })
    }

    private fun plugKind(e: Expr, caller: Bindings): ExprKind = when (val k = e.kind) {
        is TermExpr -> {
            val t = k.term
            when {
                t is Call && isEquality(e) -> TermExpr(t.copy(args = listOf(b1!!.plugNamespaced(t.args[0], caller), b2!!.plugNamespaced(t.args[1], caller))))
                t is Call -> TermExpr(t.copy(args = t.args.map { b1!!.plugNamespaced(it, caller) }))
                else -> TermExpr(b1!!.plugNamespaced(t, caller))
            }
        }
        is Not -> if (k.expr.kind is TermExpr) Not(k.expr.copy(kind = plugKind(k.expr, caller))) else k
        else -> k
    }

    companion object {
        /** True if [e] is a unification `a = b`. */
        fun isEquality(e: Expr): Boolean = ((e.kind as? TermExpr)?.term as? Call)?.let { it.opName == "eq" && it.args.size == 2 } == true
    }
}

/**
 * The saved expressions of the queries of a partial evaluation (OPA's `saveStack`). The top group is the current
 * query. A rule that the evaluator writes as a support rule pushes a group for its body.
 */
class SaveStack {
    private val groups = ArrayList<ArrayList<Saved>>().apply { add(ArrayList()) }

    fun pushQuery(query: List<Saved>) {
        groups += ArrayList(query)
    }

    fun popQuery(): List<Saved> = groups.removeAt(groups.lastIndex)

    fun peek(): List<Saved> = groups.last()

    fun push(saved: Saved) {
        groups.last() += saved
    }

    fun pop() {
        val group = groups.last()
        group.removeAt(group.lastIndex)
    }

    companion object {
        /** The body of the saved expressions [query], plugged for [caller]. An empty query is `true`. */
        fun plug(query: List<Saved>, caller: Bindings): Body =
            if (query.isEmpty()) listOf(Expr(TermExpr(Scalar(Bool.TRUE)))) else query.map { it.plug(caller) }
    }
}
