package rego4k.server.api

import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.INTERNAL_SERVER_ERROR
import rego4k.encodings.JsonReader
import rego4k.values.*

/**
 * Reads the JSON bodies of the requests of OPA's REST API, as OPA reads them with Go's `json.Decoder`: the first JSON
 * value of the body, with OPA's error messages. A JSON `null` is the same as a missing value.
 */
internal object RequestBodies {
    /**
     * The input in the body of a request of the Data API: the value of the key `input`. Null if the body is empty, or if
     * it has no input. If the body is not a JSON object, this function throws an [ApiError].
     */
    fun input(body: String): Value? {
        if (body.isBlank()) return null
        return when (val json = decode(body) { "body contains malformed input document: $it" }) {
            is Obj -> json["input"].takeIf { it != Null }
            Null -> null
            else -> throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "body contains malformed input document: ${unmarshal(json, "types.alias")}")
        }
    }

    /**
     * The query and the input in the body of a request of the Query API. If the body is not valid, or if the query is
     * empty, this function throws an [ApiError].
     */
    fun query(body: String): Pair<String, Value?> {
        val request = when (val json = decode(body) { "error(s) occurred while decoding request: $it" }) {
            is Obj -> json
            Null -> Obj.EMPTY
            else -> throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "error(s) occurred while decoding request: ${unmarshal(json, "types.QueryRequestV1")}")
        }
        val query = when (val q = request["query"]) {
            null, Null -> ""
            is Str -> q.value
            else -> throw ApiError(
                BAD_REQUEST, ApiError.INVALID_PARAMETER,
                "error(s) occurred while decoding request: json: cannot unmarshal ${goType(q)} into Go struct field QueryRequestV1.query of type string",
            )
        }
        if (query.isEmpty()) throw ApiError(INTERNAL_SERVER_ERROR, ApiError.INTERNAL, "cannot evaluate empty query")
        return query to request["input"].takeIf { it != Null }
    }

    /** The first JSON value of [body]. If it is not valid JSON, this function throws an [ApiError] with the [message] of Go's error. */
    private fun decode(body: String, message: (String) -> String): Value = try {
        if (body.isBlank()) throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, message("EOF"))
        JsonReader.parseFirst(body)
    } catch (e: JsonReader.JsonError) {
        // json.Decoder gives "unexpected EOF" where json.Unmarshal gives "unexpected end of JSON input".
        val go = if (e.message == "unexpected end of JSON input") "unexpected EOF" else e.message.orEmpty()
        throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, message(go))
    }

    /** Go's error when it decodes [json] into a struct of the type [type]. */
    private fun unmarshal(json: Value, type: String) = "json: cannot unmarshal ${goType(json)} into Go value of type $type"

    private fun goType(json: Value): String = when (json) {
        is Arr -> "array"
        is Str -> "string"
        is Num -> "number"
        else -> "bool"
    }
}
