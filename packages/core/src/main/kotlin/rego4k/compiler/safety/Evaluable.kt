package rego4k.compiler.safety

import rego4k.values.Str
import rego4k.ast.Expr
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.ast.traversals.collectVars

// Whether a term can be evaluated with the vars that are bound.

/** Returns true if [t] can be evaluated to a value when the [bound] vars are bound. The vars in ref paths can be unbound. */
internal fun Safety.evaluable(t: Term, bound: Set<String>): Boolean = when (t) {
    is Scalar -> true
    is Var -> t.name in bound || t.name == "input" || t.name == "data"
    is Ref -> {
        val headOk = when (val h = t.head) {
            is Var -> h.name in bound || h.name == "input" || h.name == "data"
            else -> evaluable(h, bound)
        }
        headOk && run {
            val b = bound.toMutableSet()
            t.path.all { p ->
                when (p) {
                    is Var -> { b += p.name; true }
                    is ArrayTerm, is ObjectTerm -> unifyOutputs(p, b, b) != null
                    else -> evaluable(p, b).also { b += refOutputs(p, b) }
                }
            }
        }
    }
    is ArrayTerm -> evaluableAll(t.items, bound)
    is SetTerm -> evaluableAll(t.items, bound)
    is ObjectTerm -> evaluableAll(t.entries.flatMap { listOf(it.first, it.second) }, bound)
    // If a var of a comprehension is not a var of the body around it, it is local to the comprehension.
    is ArrayCompr, is SetCompr, is ObjectCompr -> mutableSetOf<String>().also { collectVars(t, it, true) }.all { it in bound || it !in bodyLocals }
    is Call -> evaluableAll(t.args, bound)
    is TemplateString -> t.parts.all {
        when (it) {
            is Term -> evaluable(it, bound)
            is Expr -> (it.kind as TermExpr).term.let { x -> evaluable(x, bound) } && it.with.all { w -> evaluable(w.value, bound) }
            else -> true
        }
    }
}

/**
 * Returns true if all [items] can be evaluated. The evaluator evaluates sibling terms in the order that binds
 * ref vars first (see `Evaluator.evalList`), so the vars that one item binds count as bound for the others.
 */
private fun Safety.evaluableAll(items: List<Term>, bound: Set<String>): Boolean {
    var b = bound
    while (true) {
        val nb = b + items.flatMap { refOutputs(it, b) }
        if (nb.size == b.size) break
        b = nb
    }
    return items.all { evaluable(it, b) }
}

/** For `with f as g`: returns true if [t] names a builtin or a user function. */
internal fun Safety.namesFunction(t: Term): Boolean = when {
    t is Var -> arity(t.name) != null
    t is Ref && t.head is Var && t.path.all { it is Scalar && it.value is Str } -> arity(refToName(t)) != null
    else -> false
}
