package rego4k.ast.exprkind

import rego4k.ast.*

/**
 * `left and right` / `left or right`: an existence check over both operands that binds nothing. Needs
 * `import rego.v2` or `import future.keywords.and` / `future.keywords.or`.
 *
 * ```rego
 * import rego.v2
 *
 * allow if input.admin or input.owner == input.user
 * # Logic.Or(Expr(TermExpr(input.admin)), Expr(TermExpr(equal(input.owner, input.user))))
 *
 * allow if (a and b) or c
 * # Logic.Or(Expr(Logic.And(Expr(TermExpr(a)), Expr(TermExpr(b)))), Expr(TermExpr(c))): parentheses group without a Block
 *
 * allow if { { x; y } or z }
 * # Logic.Or(Expr(Block([TermExpr(x), TermExpr(y)])), Expr(TermExpr(z))): a braced group is a Block operand
 * # (inside a body: straight after `if`, a brace opens the body itself)
 * ```
 */
sealed interface Logic : ExprKind {
    val left: Expr
    val right: Expr

    /** `left and right`: succeeds once if both operands have a solution. */
    data class And(override val left: Expr, override val right: Expr) : Logic

    /** `left or right`: succeeds once if either operand has a solution (the right isn't tried if the left has one). */
    data class Or(override val left: Expr, override val right: Expr) : Logic
}
