package rego4k.ast.exprkind

import rego4k.ast.term.*

/**
 * `some x, y`: declares [vars] as local to the body, so they don't refer to rules or imports of the same name.
 * Binds nothing by itself; later expressions do.
 *
 * ```rego
 * some i, j                   # SomeDecl([i, j])
 * input.matrix[i][j] > 0      # TermExpr(gt(input.matrix[i][j], 0)): i and j are then found by iteration
 * ```
 */
data class SomeDecl(val vars: List<Var>) : ExprKind
