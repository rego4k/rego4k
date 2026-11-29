package rego4k.ast

/** `some k, v in coll` / `some v in coll` */
data class SomeIn(val key: Term?, val value: Term, val collection: Term) : ExprKind
