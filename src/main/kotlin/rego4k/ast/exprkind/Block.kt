package rego4k.ast.exprkind

import rego4k.ast.*

/**
 * A group of expressions in braces, evaluated as one: it succeeds at most once and its variables stay inside.
 * Written under `not`, or as an operand of `and`/`or`; the parser also uses one to nest an expression that
 * gains a second `not` or set of `with` modifiers.
 *
 * ```rego
 * not {                        # Expr(Block([user.admin, user.active]), negated = true)
 *     user.admin
 *     user.active
 * }
 * { a; b } or c                # Logic(or, Block([a, b]), c), as an expression inside a body
 * not not allow                # the inner `not allow` is wrapped in a Block
 * ```
 */
data class Block(val body: Body) : ExprKind
