package rego4k.ast.exprkind

import rego4k.ast.term.*

/** A plain term, or a call used as a statement (`x = 1`, `count(a) > 0`, `f(x)`). */
data class TermExpr(val term: Term) : ExprKind
