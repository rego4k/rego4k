package rego4k.ast.exprkind

import rego4k.ast.term.*

/**
 * A term used as a statement: it succeeds if it is defined and not `false`. Unifications, assignments and
 * comparisons are calls, so they are TermExprs too.
 *
 * ```rego
 * input.admin                 # TermExpr(input.admin): succeeds unless undefined or false
 * x := count(xs)              # TermExpr(assign(x, count(xs)))
 * [a, b] = pair               # TermExpr(eq(ArrayTerm([a, b]), pair)): unification, binding a and b
 * count(xs) > 0               # TermExpr(gt(count(xs), 0))
 * check(input.user)           # TermExpr(check(input.user)): a function call used for its truth
 * ```
 */
data class TermExpr(val term: Term) : ExprKind
