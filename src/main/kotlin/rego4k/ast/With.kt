package rego4k.ast

import rego4k.ast.term.*

data class With(val target: Ref, val value: Term)
