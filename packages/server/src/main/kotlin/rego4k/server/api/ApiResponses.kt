package rego4k.server.api

import rego4k.builtins.contexts.ProvidedValues
import rego4k.decisions.encodings.ProvidedJson
import rego4k.values.*

/**
 * The documents in the responses of OPA's REST API. If a request asks for the provided values (see [providedRequested]),
 * the response also has the key `provided`: the provided values that the query read, in the form of a signed decision
 * (see [ProvidedJson]). OPA has no such key.
 */
internal object ApiResponses {
    /**
     * The response of the Data API: `{"result": output}`, or `{}` if [output] is undefined. If the request had no input
     * ([inputMissing]), OPA adds a warning. If [provided] is not null, the response has it.
     */
    fun data(output: Value?, inputMissing: Boolean, provided: ProvidedValues?): Value = Obj.of(
        *listOfNotNull(
            output?.let { "result" to it },
            if (inputMissing) "warning" to Obj.of("code" to Str("api_usage_warning"), "message" to Str("'input' key missing from the request")) else null,
            provided?.let { "provided" to ProvidedJson.write(it) },
        ).toTypedArray(),
    )

    /**
     * The response of the Query API: `{"result": [...]}` with the bindings of each solution, or `{}` if there is none.
     * If [provided] is not null, the response has it.
     */
    fun query(solutions: List<Map<String, Value>>, provided: ProvidedValues?): Value = Obj.of(
        *listOfNotNull(
            if (solutions.isEmpty()) null else "result" to Arr(solutions.map { s -> Obj(s.map { (name, value) -> Str(name) to value }) }),
            provided?.let { "provided" to ProvidedJson.write(it) },
        ).toTypedArray(),
    )
}
