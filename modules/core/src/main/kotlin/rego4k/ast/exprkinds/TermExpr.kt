package rego4k.ast.exprkinds

import rego4k.ast.traversals.equalNodes
import rego4k.ast.terms.*

/**
 * A term that is used as a statement. It succeeds if the term is defined and is not `false`.
 * Unifications, assignments and comparisons are calls. Thus they are also TermExprs.
 *
 * ```rego
 * input.admin                 # TermExpr(input.admin): succeeds unless undefined or false
 * x := count(xs)              # TermExpr(assign(x, count(xs)))
 * [a, b] = pair               # TermExpr(eq(ArrayTerm([a, b]), pair)): unification, binding a and b
 * count(xs) > 0               # TermExpr(gt(count(xs), 0))
 * check(input.user)           # TermExpr(check(input.user)): a function call used for its truth
 * ```
 */
data class TermExpr(val term: Term) : ExprKind {
    private val hash = term.hashCode() // The parts computed their hashes when they were made, so this needs no recursion.

    override fun equals(other: Any?) = other is TermExpr && equalNodes(this, other)
    override fun hashCode() = hash
}
