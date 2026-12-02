package rego4k.server.api

import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.core.Status.Companion.OK
import rego4k.encodings.JsonWriter
import rego4k.values.*

/** The responses of OPA's REST API, as JSON. A set in a result is a JSON array, as in OPA. */
internal object ApiResponses {
    /** `{}` for a health check, or another JSON [body] with the status 200. */
    fun ok(body: Value): Response = json(OK, body)

    /**
     * The response of the Data API: `{"result": output}`, or `{}` if [output] is undefined. If the request had no input
     * ([inputMissing]), OPA adds a warning.
     */
    fun data(output: Value?, inputMissing: Boolean): Response = ok(
        Obj.of(
            *listOfNotNull(
                output?.let { "result" to it },
                if (inputMissing) "warning" to Obj.of("code" to Str("api_usage_warning"), "message" to Str("'input' key missing from the request")) else null,
            ).toTypedArray(),
        ),
    )

    /** The response of the Query API: `{"result": [...]}` with the bindings of each solution, or `{}` if there is none. */
    fun query(solutions: List<Map<String, Value>>): Response =
        ok(if (solutions.isEmpty()) Obj.EMPTY else Obj.of("result" to Arr(solutions.map { s -> Obj(s.map { (name, value) -> Str(name) to value }) })))

    /** A signed decision: the JSON text of its DSSE envelope. */
    fun envelope(envelope: String): Response = Response(OK).header("Content-Type", JSON).body(envelope)

    /** The body of [error], as OPA writes it. Each error of Rego has its code, its message and its location. */
    fun error(error: ApiError): Response = json(
        error.status,
        Obj.of(
            *listOfNotNull(
                "code" to Str(error.code),
                "message" to Str(error.message),
                if (error.errors.isEmpty()) null else "errors" to Arr(
                    error.errors.map { e ->
                        Obj.of(
                            *listOfNotNull(
                                "code" to Str(e.code),
                                "message" to Str(e.message),
                                e.location?.let { "location" to Obj.of("file" to Str(it.file), "row" to Num(it.row), "col" to Num(it.col)) },
                            ).toTypedArray(),
                        )
                    },
                ),
            ).toTypedArray(),
        ),
    )

    private fun json(status: Status, body: Value): Response = Response(status).header("Content-Type", JSON).body(JsonWriter.write(body).toString())

    private const val JSON = "application/json"
}
