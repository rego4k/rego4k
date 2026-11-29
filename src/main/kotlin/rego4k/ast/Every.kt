package rego4k.ast

/** `every k, v in domain { body }` */
data class Every(val key: Term?, val value: Term, val domain: Term, val body: Body) : ExprKind
