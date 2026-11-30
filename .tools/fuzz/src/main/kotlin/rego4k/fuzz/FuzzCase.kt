package rego4k.fuzz

import rego4k.values.Value

/**
 * One query that both engines evaluate. The fields have the same meaning as in a case of the OPA conformance suite.
 * The [name] identifies the source of the case, for example `g1-42/reversed` (seed 1, program 42, transformation `reversed`).
 */
data class FuzzCase(val name: String, val modules: List<String>, val query: String, val input: Value?, val data: Value)
