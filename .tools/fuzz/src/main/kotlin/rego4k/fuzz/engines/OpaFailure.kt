package rego4k.fuzz.engines

import rego4k.fuzz.comparison.Json
import rego4k.fuzz.comparison.Outcome

/**
 * Reads an error response of OPA: `{"errors": [{"code": ..., "message": ...}]}`, or one error without the list.
 * The outcome is the first error. If the error has no Rego error code, OPA could not run the case.
 */
internal fun opaFailure(response: Json.Object): Outcome {
    val error = ((response["errors"] as Json.Array?)?.items?.firstOrNull() ?: response) as Json.Object
    val code = (error["code"] as Json.Text).value
    val message = (error["message"] as Json.Text).value
    return if (code.startsWith("rego_") || code.startsWith("eval_")) Outcome.Failure(code, message) else Outcome.Unsupported("$code: $message")
}
