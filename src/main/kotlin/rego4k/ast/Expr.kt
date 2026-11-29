package rego4k.ast

import rego4k.ast.exprkind.*

data class Expr(
    val kind: ExprKind,
    val negated: Boolean = false,
    val with: List<With> = emptyList(),
    val location: Location? = null,
)
