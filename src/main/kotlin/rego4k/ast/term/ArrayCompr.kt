package rego4k.ast.term

import rego4k.ast.*

data class ArrayCompr(val head: Term, val body: Body) : Term
