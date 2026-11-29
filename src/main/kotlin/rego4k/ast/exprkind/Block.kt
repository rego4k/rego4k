package rego4k.ast.exprkind

import rego4k.ast.*

/**
 * A group of expressions in braces, evaluated as one: it succeeds at most once and its variables stay inside.
 * Written under `not`, or as an operand of `and`/`or`; the parser also uses one to nest an expression that
 * gains a second `not` or set of `with` modifiers.
 *
 * ```rego
 * not {
 *     user.admin
 *     user.active
 * }
 * # Expr(Block([TermExpr(user.admin), TermExpr(user.active)]), negated = true)
 *
 * { a; b } or c
 * # Logic.Or(Expr(Block([TermExpr(a), TermExpr(b)])), Expr(TermExpr(c))), as an expression inside a body
 *
 * not not allow
 * # Expr(Block([Expr(TermExpr(allow), negated = true)]), negated = true): the inner `not allow` is wrapped in a Block
 * ```
 */
data class Block(val body: Body) : ExprKind
