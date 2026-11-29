package rego4k.ast.exprkind

import rego4k.ast.*

/** `left and right` / `left or right`: an existence check over both operands; binds nothing. */
data class Logic(val isAnd: Boolean, val left: Expr, val right: Expr) : ExprKind
