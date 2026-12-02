package rego4k.server.opa

import org.http4k.core.Request
import org.http4k.lens.ParamMeta.BooleanParam
import org.http4k.lens.Query

/**
 * The query parameter `provided` of the Data API and the Query API: a boolean, as OPA's parameters `metrics` and
 * `provenance`. The lens gives each value of the parameter. [providedRequested] reads them.
 */
internal val providedParameter = Query.mapWithNewMeta({ it }, { it }, BooleanParam).multi
    .optional("provided", "If true, the response also has the provided values that the query read, in the form of a signed decision")

/**
 * True if the [request] asks for the provided values, as OPA's `getBoolParam` reads a boolean parameter. A value is
 * `true` in any case, or the parameter has one empty value (`?provided`). Each other value is false, with no error.
 */
internal fun providedRequested(request: Request): Boolean {
    val values = providedParameter(request) ?: return false
    return values == listOf("") || values.any { it.lowercase() == "true" }
}
