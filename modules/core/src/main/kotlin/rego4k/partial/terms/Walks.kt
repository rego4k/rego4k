package rego4k.partial.terms

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.With
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.ArrayCompr
import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.Call
import rego4k.ast.terms.ObjectCompr
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.Ref
import rego4k.ast.terms.SetCompr
import rego4k.ast.terms.SetTerm
import rego4k.ast.terms.Term

// The walks of OPA's `ast.Transform` and `ast.WalkRefs` over the terms of the partial evaluator. A walk enters
// closures. The operator of a call is a ref, as in OPA.

/**
 * [t] with each term replaced by [f], from the outside in (OPA's `ast.Transform`): [f] gets a term first, and the walk
 * then enters the parts of its result. A null result keeps the term.
 */
fun transform(t: Term, f: (Term) -> Term?): Term {
    val x = f(t) ?: t
    return when (x) {
        is Ref -> joined(transform(x.head, f), x.path.map { transform(it, f) })
        is Call -> x.copy(args = x.args.map { transform(it, f) })
        is ArrayTerm -> arrayOf(x.items.map { transform(it, f) })
        is SetTerm -> setOf(x.items.map { transform(it, f) })
        is ObjectTerm -> objectOf(x.entries.map { (k, v) -> transform(k, f) to transform(v, f) })
        is ArrayCompr -> x.copy(head = transform(x.head, f), body = transform(x.body, f))
        is SetCompr -> x.copy(head = transform(x.head, f), body = transform(x.body, f))
        is ObjectCompr -> x.copy(key = transform(x.key, f), value = transform(x.value, f), body = transform(x.body, f))
        else -> x
    }
}

fun transform(body: Body, f: (Term) -> Term?): Body = body.map { transform(it, f) }

fun transform(e: Expr, f: (Term) -> Term?): Expr {
    val kind = when (val k = e.kind) {
        is TermExpr -> TermExpr(transform(k.term, f))
        is Not -> Not(transform(k.expr, f))
        is Every -> Every(k.key?.let { transform(it, f) }, transform(k.value, f), transform(k.domain, f), transform(k.body, f))
        is Block -> Block(transform(k.body, f))
        is Logic.And -> Logic.And(transform(k.left, f), transform(k.right, f))
        is Logic.Or -> Logic.Or(transform(k.left, f), transform(k.right, f))
        else -> k
    }
    return e.copy(kind = kind, with = e.with.map { With(transform(it.target, f) as Ref, transform(it.value, f)) })
}

/** Calls [f] with each ref of [t], from the outside in, also the operators of calls. */
fun walkRefs(t: Term, f: (Ref) -> Unit) {
    when (t) {
        is Ref -> {
            f(t)
            walkRefs(t.head, f)
            t.path.forEach { walkRefs(it, f) }
        }
        is Call -> {
            walkRefs(t.op, f)
            t.args.forEach { walkRefs(it, f) }
        }
        is ArrayTerm -> t.items.forEach { walkRefs(it, f) }
        is SetTerm -> t.items.forEach { walkRefs(it, f) }
        is ObjectTerm -> t.entries.forEach { (k, v) -> walkRefs(k, f); walkRefs(v, f) }
        is ArrayCompr -> { walkRefs(t.head, f); walkRefs(t.body, f) }
        is SetCompr -> { walkRefs(t.head, f); walkRefs(t.body, f) }
        is ObjectCompr -> { walkRefs(t.key, f); walkRefs(t.value, f); walkRefs(t.body, f) }
        else -> {}
    }
}

fun walkRefs(body: Body, f: (Ref) -> Unit) = body.forEach { walkRefs(it, f) }

fun walkRefs(e: Expr, f: (Ref) -> Unit) {
    when (val k = e.kind) {
        is TermExpr -> walkRefs(k.term, f)
        is Not -> walkRefs(k.expr, f)
        is Every -> {
            k.key?.let { walkRefs(it, f) }
            walkRefs(k.value, f)
            walkRefs(k.domain, f)
            walkRefs(k.body, f)
        }
        is Block -> walkRefs(k.body, f)
        is Logic -> { walkRefs(k.left, f); walkRefs(k.right, f) }
        else -> {}
    }
    e.with.forEach { walkRefs(it.target, f); walkRefs(it.value, f) }
}

/** True if [t] has a ref or a call, also in a closure. The operator of a call in a closure is a ref. */
fun hasRefOrCall(t: Term): Boolean {
    var found = false
    walkRefs(t) { found = true }
    return found
}
