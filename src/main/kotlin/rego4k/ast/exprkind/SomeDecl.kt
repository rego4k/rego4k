package rego4k.ast.exprkind

import rego4k.ast.term.*

/** `some x, y` */
data class SomeDecl(val vars: List<Var>) : ExprKind
