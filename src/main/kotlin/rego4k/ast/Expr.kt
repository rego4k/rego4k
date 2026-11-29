package rego4k.ast

data class Expr(
    val kind: ExprKind,
    val negated: Boolean = false,
    val with: List<With> = emptyList(),
    val location: Location? = null,
)
