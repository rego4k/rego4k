package rego4k.partial.evaluation

import rego4k.ast.Expr
import rego4k.ast.With
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.partial.bindings.Bindings
import rego4k.partial.saves.Saved
import rego4k.partial.terms.termVars

// The saved expressions of a partial evaluation (OPA's `saveExpr`, `saveUnify`, `saveCall` and their helpers). Each
// function pushes the expression and the vars that it binds, calls the continuation, and pops them again.

/** The unification `a = b`. */
fun eq(a: Term, b: Term): Call = Call(Ref(Var("eq"), emptyList()), listOf(a, b))

/** [e] with the `with` modifiers and the location of the expression at [Eval.index] (OPA's `updateFromQuery`). */
private fun Eval.fromQuery(e: Expr): Expr = e.copy(with = savedWith(), location = expr.location)

/** Saves [e] with its terms in the binding list [b]. */
fun Eval.saveExpr(e: Expr, b: Bindings, iter: Iter) {
    s.saveStack.push(Saved(fromQuery(e), b, b))
    try {
        iter()
    } finally {
        s.saveStack.pop()
    }
}

/** Saves [e], and adds the vars that it binds to the unknowns (OPA's `saveExprMarkUnknowns`). */
fun Eval.saveExprMarkUnknowns(e: Expr, b: Bindings, iter: Iter) {
    val declArgs = (e.kind as? TermExpr)?.term?.let { (it as? Call)?.let { c -> s.arity(c.opName) } } ?: -1
    val pairs = when (val t = (e.kind as? TermExpr)?.term) {
        null -> emptyList()
        is Call -> when {
            t.opName == "eq" && t.args.size == 2 -> savePairs(t.args[0], b) + savePairs(t.args[1], b)
            declArgs == t.args.size - 1 -> savePairs(t.args.last(), b)
            else -> emptyList()
        }
        else -> savePairs(t, b)
    }
    withUnknowns(pairs) {
        s.saveStack.push(Saved(fromQuery(e), b, b))
        try {
            iter()
        } finally {
            s.saveStack.pop()
        }
    }
}

/** Saves `a = b`, and adds the vars of [a] and [b] to the unknowns. */
fun Eval.saveUnify(a: Term, b: Term, b1: Bindings, b2: Bindings, iter: Iter) {
    withUnknowns(savePairs(a, b1) + savePairs(b, b2)) {
        s.saveStack.push(Saved(fromQuery(Expr(TermExpr(eq(a, b)))), b1, b2))
        try {
            iter()
        } finally {
            s.saveStack.pop()
        }
    }
}

/** Saves the call [terms] (the operator, then the args). If the call has an output arg, its vars become unknowns. */
fun Eval.saveCall(declArgs: Int, terms: List<Term>, iter: Iter) {
    val call = Expr(TermExpr(Call(terms[0] as Ref, terms.drop(1))))
    val pairs = if (declArgs == terms.size - 2) savePairs(terms.last(), bindings) else emptyList()
    withUnknowns(pairs) {
        s.saveStack.push(Saved(fromQuery(call), bindings, null))
        try {
            iter()
        } finally {
            s.saveStack.pop()
        }
    }
}

/** Saves the [exprs] of a negation, plugged already, with the `with` modifiers of the expression at [Eval.index]. */
fun Eval.saveInlinedNegatedExprs(exprs: List<Expr>, iter: Iter) {
    val with = savedWith().map { With(it.target, bindings.plugNamespaced(it.value, caller.bindings)) }
    exprs.forEach { s.saveStack.push(Saved(it.copy(with = with), null, null)) }
    try {
        iter()
    } finally {
        repeat(exprs.size) { s.saveStack.pop() }
    }
}

/** Calls [iter] with the vars of [pairs] in the unknowns. */
private fun Eval.withUnknowns(pairs: List<Pair<Var, Bindings>>, iter: Iter) {
    pairs.forEach { (v, b) -> s.saveSet.push(listOf(v), b) }
    try {
        iter()
    } finally {
        repeat(pairs.size) { s.saveSet.pop() }
    }
}

/**
 * The unbound vars of [t] with their binding lists, after the bindings of [b] (OPA's `getSavePairsFromTerm`). The
 * walk does not enter closures or the heads of refs.
 */
fun savePairs(t: Term, b: Bindings): List<Pair<Var, Bindings>> {
    if (t is Var) return listOf(t to b)
    return termVars(t, refHeads = false, closures = false).flatMap { v ->
        val (y, next) = b.apply(v)
        savePairs(y, next)
    }
}
