package rego4k.ast.term

import rego4k.ast.*

data class SetCompr(val head: Term, val body: Body) : Term
