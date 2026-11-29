package rego4k.ast.exprkind

import rego4k.ast.*

/**
 * `left and right` / `left or right` ([isAnd] picks which): an existence check over both operands that binds
 * nothing. Needs `import rego.v2` or `import future.keywords.and` / `future.keywords.or`.
 *
 * ```rego
 * import rego.v2
 *
 * allow if input.admin or input.owner == input.user      # Logic(isAnd = false, ...)
 * allow if (a and b) or c                                # parentheses group without a Block
 * allow if { { x; y } or z }                             # a braced group is a Block operand (inside a body:
 *                                                        # straight after `if`, a brace opens the body itself)
 * ```
 */
data class Logic(val isAnd: Boolean, val left: Expr, val right: Expr) : ExprKind
