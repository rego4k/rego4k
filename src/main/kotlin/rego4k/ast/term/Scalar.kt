package rego4k.ast.term

import rego4k.Value

data class Scalar(val value: Value) : Term
