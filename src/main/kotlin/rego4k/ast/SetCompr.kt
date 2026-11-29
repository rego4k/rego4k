package rego4k.ast

data class SetCompr(val head: Term, val body: Body) : Term
