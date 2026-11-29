package rego4k.ast

import rego4k.Value

data class Scalar(val value: Value) : Term
