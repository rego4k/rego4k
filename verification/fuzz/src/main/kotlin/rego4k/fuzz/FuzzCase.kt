package rego4k.fuzz

import rego4k.partial.PartialOptions

/**
 * One query that both engines evaluate. The fields have the same meaning as in a case of the OPA conformance suite.
 * The [name] identifies the source of the case, for example `g1-42/reversed` (seed 1, program 42, transformation `reversed`).
 * The [input] and the [data] are JSON text, so that each engine reads the same text, for example the number `1.0`.
 * If the case is [strict], a builtin error stops the query, as with `strict_error` in the suite. If the case has
 * [unknowns] (refs such as `input.a`), the engines evaluate the query partially, as `opa eval --partial -u` does, with the
 * [options].
 */
data class FuzzCase(
    val name: String,
    val modules: List<String>,
    val query: String,
    val input: String?,
    val data: String,
    val strict: Boolean = false,
    val unknowns: List<String>? = null,
    val options: PartialOptions = PartialOptions(),
)
