package rego4k.compiler.typecheck

import rego4k.ast.Expr
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.sources.Location
import rego4k.ast.terms.Call
import rego4k.ast.terms.Term
import rego4k.ast.traversals.walk
import java.util.IdentityHashMap
import rego4k.optins.Rego4kVolatile

/** A term of an expression (see [ExprTerms]): the [location] of the expression, and true if the term is a `with` value. */
@Rego4kVolatile class ExprTerm(val term: Term, val location: Location?, val inWith: Boolean)

/**
 * The terms of expressions and of their nested expressions, for the type checker. The checker examines the refs
 * ([RefChecker]) and the comprehensions of these terms for each expression of a body. As in OPA, it examines each
 * expression of a nested `not { }` body again with each `not` around it. Thus [of] keeps the terms of each `not` and
 * each block, and walks each nested body only one time. Then 10000 nested `not { }` bodies take linear time.
 */
@Rego4kVolatile class ExprTerms {
    private val kept = IdentityHashMap<Expr, List<ExprTerm>>()

    /**
     * The terms of an expression and of its nested expressions, in the order of the source, without the bodies of
     * comprehensions. The terms of a call are its args: the name of the function is not a ref. As in OPA, the list has
     * the terms of the body of `every`. The function is deep-recursive, and adds the terms of a chain of 10000 `and` to
     * one list.
     */
    val of: DeepRecursiveFunction<Expr, List<ExprTerm>> = DeepRecursiveFunction { e ->
        kept[e] ?: mutableListOf<ExprTerm>().also { out ->
            walk<Any>(e) { node ->
                when {
                    node is ExprTerm -> { out += node; emptyList() }
                    node !== e && isNested(node as Expr) -> { out += callRecursive(node); emptyList() }
                    else -> parts(node)
                }
            }
            if (isNested(e)) kept[e] = out
        }
    }

    /** True for a `not` and a block. The type checker examines each expression in them again (see [ExprTerms]). */
    private fun isNested(e: Expr) = e.kind is Not || e.kind is Block

    /** The terms and the nested expressions of [x], in the order of the source: its kind, then its `with` modifiers. */
    private fun parts(x: Expr): List<Any> = when (val k = x.kind) {
        is TermExpr -> (k.term.let { if (it is Call) it.args else listOf(it) }).map { ExprTerm(it, x.location, false) }
        is Not -> listOf(k.expr)
        is Every -> listOfNotNull(k.key, k.value, k.domain).map { ExprTerm(it, x.location, false) } + k.body
        is Block -> k.body
        is Logic -> listOf(k.left, k.right)
        is SomeIn, is SomeDecl -> emptyList()
    } + x.with.map { ExprTerm(it.value, x.location, true) }
}
