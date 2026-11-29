package rego4k.ast.exprkind

import rego4k.ast.*

/** A braced or parenthesised group of expressions, used with `and`/`or`/`not` (succeeds at most once, own scope). */
data class Block(val body: Body) : ExprKind
