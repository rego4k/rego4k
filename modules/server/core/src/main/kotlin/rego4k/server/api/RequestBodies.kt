package rego4k.server.api

import rego4k.partial.PartialOptions
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.INTERNAL_SERVER_ERROR
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.server.api.errors.ApiError
import rego4k.values.*
import rego4k.optins.Rego4kVolatile

/** The body of a request of the Data API: `{"input": ...}`. A null [input] is undefined, as in OPA for a request with no input. */
class DataRequest(val input: Value?) {
    fun json(): String = JsonWriter.write(Obj.of(*listOfNotNull(input?.let { "input" to it }).toTypedArray())).toString()
}

/** The body of a request of the Query API: `{"query": "...", "input": ...}`. A null [input] is undefined. */
class QueryRequest(val query: String, val input: Value?) {
    fun json(): String = JsonWriter.write(Obj.of("query" to Str(query), *listOfNotNull(input?.let { "input" to it }).toTypedArray())).toString()
}

/**
 * The body of a request of the Compile API: `{"query": "...", "input": ..., "unknowns": [...], "options": {...}}`. A
 * null [input] is undefined. Null [unknowns] are OPA's default, `input`. The [options] hold `disableInlining` and
 * `nondeterministicBuiltins`. The Compile API has no shallow inlining.
 */
class CompileRequest(val query: String, val input: Value?, val unknowns: List<String>?, val options: PartialOptions) {
    fun json(): String = JsonWriter.write(
        Obj.of(
            *listOfNotNull(
                "query" to Str(query),
                input?.let { "input" to it },
                unknowns?.let { "unknowns" to Arr(it.map(::Str)) },
                "options" to Obj.of(
                    "disableInlining" to Arr(options.disableInlining.map(::Str)),
                    "nondeterministicBuiltins" to Bool(options.nondeterministicBuiltins),
                ),
            ).toTypedArray(),
        ),
    ).toString()
}

/**
 * Reads the JSON bodies of the requests of OPA's REST API, as OPA reads them with Go's `json.Decoder`: the first JSON
 * value of the body, with OPA's error messages. A JSON `null` is the same as a missing value.
 */
@Rego4kVolatile object RequestBodies {
    /**
     * The body of a request of the Data API. The input is the value of the key `input`, or null if the body is empty or
     * has no input. If the body is not a JSON object, this function throws an [ApiError].
     */
    fun data(body: String): DataRequest {
        if (body.isBlank()) return DataRequest(null)
        return when (val json = decode(body) { "body contains malformed input document: $it" }) {
            is Obj -> DataRequest(json["input"].takeIf { it != Null })
            Null -> DataRequest(null)
            else -> throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "body contains malformed input document: ${unmarshal(json, "types.alias")}")
        }
    }

    /**
     * The body of a request of the Query API. If the body is not valid, or if the query is empty, this function throws
     * an [ApiError].
     */
    fun query(body: String): QueryRequest {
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
        return QueryRequest(query, request["input"].takeIf { it != Null })
    }

    /**
     * The body of a request of the Compile API. A member with the wrong JSON type gives Go's error of the member, for
     * example `json: cannot unmarshal number into Go struct field CompileRequestV1.query of type string`. The query can
     * be empty: the route examines it after the parse.
     */
    fun compile(body: String): CompileRequest {
        val request = when (val json = decode(body) { "$DECODING: $it" }) {
            is Obj -> json
            Null -> Obj.EMPTY
            else -> throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "$DECODING: ${unmarshal(json, "types.CompileRequestV1")}")
        }
        val options = member(request["options"], "options", OPTIONS_TYPE) { it as? Obj } ?: Obj.EMPTY
        return CompileRequest(
            member(request["query"], "query", "string") { (it as? Str)?.value } ?: "",
            request["input"].takeIf { it != Null },
            member(request["unknowns"], "unknowns", "[]string") { strings(it, "unknowns") },
            PartialOptions(
                member(options["disableInlining"], "options.disableInlining", "[]string") { strings(it, "options.disableInlining") }.orEmpty(),
                nondeterministicBuiltins = member(options["nondeterministicBuiltins"], "options.nondeterministicBuiltins", "bool") { (it as? Bool)?.value } ?: false,
            ),
        )
    }

    /**
     * The [value] of the member [field] of `CompileRequestV1`, read by [read], or null for no value. If [read] gives
     * null, the value has the wrong JSON type for the Go type [type], and this function throws Go's error.
     */
    private fun <T> member(value: Value?, field: String, type: String, read: (Value) -> T?): T? {
        if (value == null || value == Null) return null
        return read(value) ?: throw ApiError(
            BAD_REQUEST, ApiError.INVALID_PARAMETER, "$DECODING: json: cannot unmarshal ${goType(value)} into Go struct field CompileRequestV1.$field of type $type",
        )
    }

    /** The strings of the JSON array [value] of the member [field], or null if it is not an array. A `null` item is the empty string, as in Go. */
    private fun strings(value: Value, field: String): List<String>? = (value as? Arr)?.items?.mapIndexed { i, item ->
        when (item) {
            is Str -> item.value
            Null -> ""
            else -> throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "$DECODING: json: cannot unmarshal ${goType(item)} into CompileRequestV1.$field.$i of type string")
        }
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

    private const val DECODING = "error(s) occurred while decoding request"

    /** Go's text of the type of the member `options` of `CompileRequestV1`, a struct with no name. */
    private const val OPTIONS_TYPE = "struct { DisableInlining []string \"json:\\\"disableInlining,omitempty\\\"\"; " +
        "NondeterministicBuiltins bool \"json:\\\"nondeterministicBuiltins\\\"\" }"

    private fun goType(json: Value): String = when (json) {
        is Obj -> "object"
        is Arr -> "array"
        is Str -> "string"
        is Num -> "number"
        else -> "bool"
    }
}
