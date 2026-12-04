package rego4k.opa.capabilities

import rego4k.partial.PartialOptions
import rego4k.bundles.Bundle
import rego4k.values.Value

/**
 * The partial evaluation of a query, as `opa eval --partial` and OPA's Compile API (`POST /v1/compile`) do it. The
 * unknown parts of the documents stay in the result. Thus the result is a condition on the unknown parts, for example
 * `input.document.owner == "alice"`.
 */
interface PartialEvaluation {
    /**
     * The partial evaluation of [query] on [bundle] with [input], with the [unknowns] (refs such as `input.document`)
     * as unknown values, and with the [options] of the inlining and of the nondeterministic builtins. If the bundle or
     * the query has errors of Rego, the function throws an [rego4k.opa.OpaException].
     */
    fun partial(
        bundle: Bundle,
        query: String,
        input: Value? = null,
        unknowns: List<String> = listOf("input"),
        options: PartialOptions = PartialOptions(),
    ): PartialResponse
}

/**
 * The result of a partial evaluation, as the `result` of OPA's `CompileResponseV1`. [queries] has one body for each way
 * that the query can be true, as OPA's AST JSON. If it is empty, the query is never true. [support] has the modules
 * that the [queries] use, as OPA's AST JSON.
 */
data class PartialResponse(val queries: List<Value>, val support: List<Value>)
