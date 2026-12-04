package rego4k.compiler.safety

import rego4k.ast.Expr
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.optins.Rego4kVolatile

// The closures (comprehensions) in the terms of an expression.

/**
 * Returns [e] with each closure in its terms replaced by [replace] of the closure. [replace] gets an [ArrayCompr], a
 * [SetCompr] or an [ObjectCompr]. The function does not go into a closure, into a nested body, or into a `with` value.
 * It is deep-recursive, so a deep term does not overflow the stack.
 */
@Rego4kVolatile fun mapClosures(e: Expr, replace: (Term) -> Term): Expr {
    val term = DeepRecursiveFunction<Term, Term> { t ->
        when (t) {
            is Scalar, is Var -> t
            is ArrayCompr, is SetCompr, is ObjectCompr -> replace(t)
            is Ref -> t.copy(head = callRecursive(t.head), path = t.path.map { callRecursive(it) })
            is ArrayTerm -> t.copy(items = t.items.map { callRecursive(it) })
            is SetTerm -> t.copy(items = t.items.map { callRecursive(it) })
            is ObjectTerm -> t.copy(entries = t.entries.map { (k, v) -> callRecursive(k) to callRecursive(v) })
            is Call -> t.copy(args = t.args.map { callRecursive(it) })
            is TemplateString -> t.copy(parts = t.parts.map { if (it is Term) callRecursive(it) else it })
        }
    }
    return when (val k = e.kind) {
        is TermExpr -> e.copy(kind = TermExpr(term(k.term)))
        is Not -> e.copy(kind = Not(mapClosures(k.expr, replace)))
        is SomeIn -> e.copy(kind = k.copy(collection = term(k.collection)))
        else -> e
    }
}
