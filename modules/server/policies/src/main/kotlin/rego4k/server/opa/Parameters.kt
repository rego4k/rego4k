package rego4k.server.opa

import org.http4k.core.Request
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.lens.BiDiLens
import org.http4k.lens.ParamMeta.BooleanParam
import org.http4k.lens.Query
import rego4k.encodings.JsonReader
import rego4k.server.api.errors.ApiError
import rego4k.values.Value

// The query parameters of OPA's REST API. OPA reads each boolean parameter with `getBoolParam`: a value is `true` in
// any case, or the parameter has one empty value (`?pretty`). Each other value is false, with no error. OPA ignores a
// parameter that it does not know, and so do these routes.

/** A boolean query parameter with the [name], as OPA reads it. Each value of the parameter is in the lens. */
private fun booleanParameter(name: String, description: String) =
    Query.mapWithNewMeta({ it }, { it }, BooleanParam).multi.optional(name, description)

/** True if the [request] sets the boolean [parameter] (see [booleanParameter]). */
private fun isTrue(parameter: BiDiLens<Request, List<String>?>, request: Request): Boolean {
    val values = parameter(request) ?: return false
    return values == listOf("") || values.any { it.lowercase() == "true" }
}

internal val prettyParameter = booleanParameter("pretty", "If true, the JSON of the response is indented")
internal val metricsParameter = booleanParameter("metrics", "If true, the response has the timers of the evaluation in metrics")
internal val instrumentParameter = booleanParameter("instrument", "If true, the response has the metrics. rego4k gives no more metrics than with metrics=true")
internal val provenanceParameter = booleanParameter("provenance", "If true, the response has the version of rego4k and the revision of each bundle")
internal val strictParameter = booleanParameter("strict-builtin-errors", "If true, an error of a builtin stops the evaluation with 500, and is not undefined")
internal val providedParameter = booleanParameter(
    "provided", "If true, the response also has the provided values that the query read, in the form of a signed decision",
)
internal val explainParameter = Query.optional("explain", "OPA explains the evaluation. rego4k accepts the parameter and ignores it, for now")
internal val bundlesParameter = booleanParameter("bundles", "OPA checks that each bundle is active. rego4k reads each bundle before it serves")
internal val pluginsParameter = booleanParameter("plugins", "OPA checks that each plugin is OK. rego4k has no plugins")
internal val excludePluginParameter = Query.multi.optional("exclude-plugin", "A plugin that the check of the plugins ignores")

/**
 * The input of the `GET` form of the Data API: the JSON text of the last value of the parameter `input`. If the text is
 * not JSON, the lens throws OPA's error.
 */
internal val inputParameter = Query.map(::parsedInput).multi.optional("input", "The input document, as JSON text")

/** The Rego query of the `GET` form of the Query API. */
internal val queryParameter = Query.multi.optional("q", "The Rego query")

private fun parsedInput(text: String): Value = try {
    JsonReader.parse(text)
} catch (e: JsonReader.JsonError) {
    throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "parameter contains malformed input document: ${e.message}")
}

/** The options of a request of the Data API or the Query API, from its query parameters. */
internal class Options(request: Request) {
    val pretty = isTrue(prettyParameter, request)
    val metrics = isTrue(metricsParameter, request) || isTrue(instrumentParameter, request)
    val provenance = isTrue(provenanceParameter, request)
    val strictBuiltinErrors = isTrue(strictParameter, request)
    val provided = isTrue(providedParameter, request)
}
