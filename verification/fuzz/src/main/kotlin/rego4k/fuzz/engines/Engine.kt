package rego4k.fuzz.engines

import rego4k.fuzz.FuzzCase
import rego4k.fuzz.comparison.Outcome

/** An engine that evaluates the query of a [FuzzCase]. If the case is not strict, builtin errors make a call undefined, as in OPA by default. */
fun interface Engine : AutoCloseable {
    fun eval(case: FuzzCase): Outcome

    override fun close() {}
}
