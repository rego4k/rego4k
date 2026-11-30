package rego4k.ast.exprkinds

import rego4k.ast.*
import rego4k.parser.body

/**
 * A group of expressions in braces. The evaluator evaluates the group as one expression.
 * A block succeeds a maximum of one time, and its variables stay inside it.
 * A block can come after `not`, or it can be an operand of `and` or `or`.
 * The parser also uses a block to nest an expression that gets a second `not` or a second set of `with` modifiers.
 *
 * ```rego
 * not {
 *     user.admin
 *     user.active
 * }
 * # Expr(Block([TermExpr(user.admin), TermExpr(user.active)]), negated = true)
 * ```
 *
 * As an operand of `or`, inside a body:
 *
 * ```rego
 * { a; b } or c
 * # Logic.Or(Expr(Block([TermExpr(a), TermExpr(b)])), Expr(TermExpr(c)))
 * ```
 *
 * For a second `not`, the parser puts the inner `not allow` in a block:
 *
 * ```rego
 * not not allow
 * # Expr(Block([Expr(TermExpr(allow), negated = true)]), negated = true)
 * ```
 */
data class Block(val body: Body) : ExprKind
