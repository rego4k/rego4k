package rego4k.ast.exprkind

import rego4k.ast.*
import rego4k.ast.term.*

/** `every k, v in domain { body }` */
data class Every(val key: Term?, val value: Term, val domain: Term, val body: Body) : ExprKind
