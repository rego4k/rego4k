package rego4k.ast.exprkinds

import rego4k.ast.traversals.equalNodes
import rego4k.ast.*
import rego4k.parser.body

/**
 * A group of expressions in braces. The evaluator evaluates the group as one expression.
 * A block succeeds a maximum of one time, and its variables stay inside it.
 * A block can come after `not`, or it can be an operand of `and` or `or`.
 * The parser also uses a block to nest an expression that gets a second set of `with` modifiers.
 *
 * ```rego
 * not {
 *     user.admin
 *     user.active
 * }
 * # Expr(Not(Expr(Block([TermExpr(user.admin), TermExpr(user.active)]))))
 * ```
 *
 * As an operand of `or`, inside a body:
 *
 * ```rego
 * { a; b } or c
 * # Logic.Or(Expr(Block([TermExpr(a), TermExpr(b)])), Expr(TermExpr(c)))
 * ```
 */
data class Block(val body: Body) : ExprKind {
    private val hash = body.hashCode() // The parts computed their hashes when they were made, so this needs no recursion.

    override fun equals(other: Any?) = other is Block && equalNodes(this, other)
    override fun hashCode() = hash
}
