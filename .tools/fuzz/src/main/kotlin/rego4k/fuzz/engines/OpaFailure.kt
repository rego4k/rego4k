package rego4k.fuzz.engines

import rego4k.encodings.JsonReader
import rego4k.fuzz.Outcome
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str

/**
 * Reads an error response of OPA: `{"errors": [{"code": ..., "message": ...}]}`, or one error without the list.
 * The outcome is the first error. If the error has no Rego error code, OPA could not run the case.
 */
internal fun opaFailure(body: String): Outcome {
    val response = JsonReader.parse(body) as Obj
    val error = ((response["errors"] as Arr?)?.items?.firstOrNull() ?: response) as Obj
    val code = (error["code"] as Str).value
    val message = (error["message"] as Str).value
    return if (code.startsWith("rego_") || code.startsWith("eval_")) Outcome.Failure(code, message) else Outcome.Unsupported("$code: $message")
}
