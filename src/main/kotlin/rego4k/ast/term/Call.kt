package rego4k.ast.term

import rego4k.ast.*

/** A call such as `count(x)` or `a + b`. The operator is a ref, e.g. `data.pkg.f` or `plus`. */
data class Call(val op: Ref, val args: List<Term>, val location: Location? = null) : Term {
    val opName: String get() = refToName(op)
}
