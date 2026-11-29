package rego4k.ast

data class ObjectCompr(val key: Term, val value: Term, val body: Body) : Term
