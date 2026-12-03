package rego4k.server.opa

import org.http4k.core.Request
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.lens.BiDiLens
import org.http4k.lens.ParamMeta.BooleanParam
import org.http4k.lens.Query
import rego4k.encodings.JsonReader
import rego4k.evaluator.tracers.explanations.Explanation
import rego4k.server.api.errors.ApiError
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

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

@Rego4kVolatile val prettyParameter = booleanParameter("pretty", "If true, the JSON of the response is indented")
@Rego4kVolatile val metricsParameter = booleanParameter("metrics", "If true, the response has the timers of the evaluation in metrics")
@Rego4kVolatile val instrumentParameter = booleanParameter("instrument", "If true, the response has the metrics. rego4k gives no more metrics than with metrics=true")
@Rego4kVolatile val provenanceParameter = booleanParameter("provenance", "If true, the response has the version of rego4k and the revision of each bundle")
@Rego4kVolatile val strictParameter = booleanParameter("strict-builtin-errors", "If true, an error of a builtin stops the evaluation with 500, and is not undefined")
@Rego4kVolatile val providedParameter = booleanParameter(
    "provided", "If true, the response also has the provided values that the query read, in the form of a signed decision",
)
@Rego4kVolatile val explainParameter = Query.multi.optional(
    "explain", "The explanation of the evaluation in the response: full, notes, fails or debug. Another value gives no explanation",
)
@Rego4kVolatile val bundlesParameter = booleanParameter("bundles", "OPA checks that each bundle is active. rego4k reads each bundle before it serves")
@Rego4kVolatile val pluginsParameter = booleanParameter("plugins", "OPA checks that each plugin is OK. rego4k has no plugins")
@Rego4kVolatile val excludePluginParameter = Query.multi.optional("exclude-plugin", "A plugin that the check of the plugins ignores")

/**
 * The input of the `GET` form of the Data API: the JSON text of the last value of the parameter `input`. If the text is
 * not JSON, the lens throws OPA's error.
 */
@Rego4kVolatile val inputParameter = Query.map(::parsedInput).multi.optional("input", "The input document, as JSON text")

/** The Rego query of the `GET` form of the Query API. */
@Rego4kVolatile val queryParameter = Query.multi.optional("q", "The Rego query")

private fun parsedInput(text: String): Value = try {
    JsonReader.parse(text)
} catch (e: JsonReader.JsonError) {
    throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "parameter contains malformed input document: ${e.message}")
}

/** The options of a request of the Data API or the Query API, from its query parameters. */
@Rego4kVolatile class Options(request: Request) {
    val pretty = isTrue(prettyParameter, request)
    val metrics = isTrue(metricsParameter, request) || isTrue(instrumentParameter, request)
    val provenance = isTrue(provenanceParameter, request)
    val strictBuiltinErrors = isTrue(strictParameter, request)
    val provided = isTrue(providedParameter, request)

    /** The explanation that the request asks for: the first value of `explain` that names one, as OPA reads it. */
    val explain: Explanation? = explainParameter(request)?.firstNotNullOfOrNull { value -> Explanation.entries.firstOrNull { it.text == value } }
}
