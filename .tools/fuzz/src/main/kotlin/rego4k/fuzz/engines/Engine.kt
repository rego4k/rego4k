package rego4k.fuzz.engines

import rego4k.fuzz.FuzzCase
import rego4k.fuzz.Outcome

/** An engine that evaluates the query of a [FuzzCase]. Builtin errors make a call undefined, as in OPA by default. */
fun interface Engine {
    fun eval(case: FuzzCase): Outcome
}
