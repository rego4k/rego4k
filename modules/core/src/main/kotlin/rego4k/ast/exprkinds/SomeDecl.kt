package rego4k.ast.exprkinds

import rego4k.ast.terms.*

/**
 * `some x, y`: it declares [vars] as local to the body.
 * Thus they do not refer to rules or imports that have the same name.
 * The declaration itself binds no variables. Later expressions bind them.
 *
 * ```rego
 * some i, j                   # SomeDecl([i, j])
 * input.matrix[i][j] > 0      # TermExpr(gt(input.matrix[i][j], 0)): i and j are then found by iteration
 * ```
 */
data class SomeDecl(val vars: List<Var>) : ExprKind
