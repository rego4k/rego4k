package rego4k.opa.capabilities

import rego4k.bundles.Bundle
import rego4k.evaluator.tracers.explanations.Explanation
import rego4k.values.Value

/**
 * The evaluation of Rego, as `opa eval` and OPA's Query API and Data API do it. The [Bundle] holds the policy and the
 * data. A null input is no input.
 *
 * If the bundle or the query has errors of Rego, or if the evaluation fails, the functions throw an
 * [rego4k.opa.OpaException] with the errors.
 */
interface Evaluation {
    /**
     * The bindings of each solution of the Rego [query], as `opa eval -b . <query>` and `POST /v1/query` give them.
     * In OPA, a query with one expression has one solution if the expression has a value, even the value `false`.
     */
    fun query(bundle: Bundle, query: String, input: Value? = null, options: EvalOptions = EvalOptions()): QueryResponse

    /**
     * The document at the [path] of `data`, as `POST /v1/data/{path}` gives it. The [path] has the form `authz/allow`.
     * The empty path is all of `data`.
     */
    fun data(bundle: Bundle, path: String, input: Value? = null, options: EvalOptions = EvalOptions()): DataResponse
}

/**
 * The options of an evaluation. If [strictBuiltinErrors] is true, an error of a builtin stops the evaluation, as
 * `--strict-builtin-errors` does. Else the call is undefined. If [explain] is not null, the response has the
 * explanation in this form, as `--explain` gives it.
 */
data class EvalOptions(val strictBuiltinErrors: Boolean = false, val explain: Explanation? = null)

/**
 * The response of a query, as OPA's `QueryResponseV1`: the bindings of each solution in [result], and the lines of OPA's
 * text of the trace in [explanation] (`--format pretty`). The [explanation] is empty if the request asks for none.
 */
data class QueryResponse @JvmOverloads constructor(val result: List<Map<String, Value>>, val explanation: List<String> = emptyList())

/**
 * The response of the Data API, as OPA's `DataResponseV1`: the document in [result], or null if it is undefined, and the
 * lines of OPA's text of the trace in [explanation].
 */
data class DataResponse @JvmOverloads constructor(val result: Value?, val explanation: List<String> = emptyList())
