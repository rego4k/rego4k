package rego4k.ast

data class ArrayCompr(val head: Term, val body: Body) : Term
