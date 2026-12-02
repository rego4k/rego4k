package rego4k.server.api

import rego4k.values.*

/** The documents in the responses of OPA's REST API. */
internal object ApiResponses {
    /**
     * The response of the Data API: `{"result": output}`, or `{}` if [output] is undefined. If the request had no input
     * ([inputMissing]), OPA adds a warning.
     */
    fun data(output: Value?, inputMissing: Boolean): Value = Obj.of(
        *listOfNotNull(
            output?.let { "result" to it },
            if (inputMissing) "warning" to Obj.of("code" to Str("api_usage_warning"), "message" to Str("'input' key missing from the request")) else null,
        ).toTypedArray(),
    )

    /** The response of the Query API: `{"result": [...]}` with the bindings of each solution, or `{}` if there is none. */
    fun query(solutions: List<Map<String, Value>>): Value =
        if (solutions.isEmpty()) Obj.EMPTY else Obj.of("result" to Arr(solutions.map { s -> Obj(s.map { (name, value) -> Str(name) to value }) }))
}
