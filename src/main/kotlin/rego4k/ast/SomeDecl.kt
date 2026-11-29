package rego4k.ast

/** `some x, y` */
data class SomeDecl(val vars: List<Var>) : ExprKind
