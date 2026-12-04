package rego4k.server.opa

import rego4k.partial.PartialResult
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import rego4k.builtins.contexts.ProvidedValues
import rego4k.signing.verifier.encodings.ProvidedJson
import rego4k.encodings.JsonWriter
import rego4k.server.bundles.HostedPolicy
import rego4k.values.*
import rego4k.evaluator.tracers.TraceEvent
import rego4k.evaluator.tracers.explanations.Explanation
import rego4k.optins.Rego4kVolatile

/**
 * The documents in the responses of OPA's Data API, Query API and Compile API, with the parts that the [options] of the request
 * ask for: the [Metrics], the provenance and the provided values that the query read. OPA has no provided values.
 */
@Rego4kVolatile class Responses(val options: Options) {
    /** The timers of the evaluation, if the request asks for them. */
    val metrics = Metrics()

    /** The events of the trace of the evaluation, if the request asks for an explanation. Else null. */
    val trace: MutableList<TraceEvent>? = if (options.explain != null) ArrayList() else null

    /**
     * The response of the Data API: `{"result": output}`, or `{}` if [output] is undefined. If the `POST` form had no
     * input ([inputMissing]), OPA adds a warning. With `provenance`, the response names the [policy].
     */
    fun data(output: Value?, inputMissing: Boolean, provided: ProvidedValues, policy: HostedPolicy): Response = respond(
        output?.let { "result" to it },
        explanation(output != null),
        if (inputMissing) "warning" to Obj.of("code" to Str("api_usage_warning"), "message" to Str("'input' key missing from the request")) else null,
        if (options.provenance) "provenance" to provenance(policy) else null,
        provided(provided),
    )

    /** The response of the Query API: `{"result": [...]}` with the bindings of each solution, or `{}` if there is none. */
    fun query(solutions: List<Map<String, Value>>, provided: ProvidedValues): Response = respond(
        if (solutions.isEmpty()) null else "result" to Arr(solutions.map { s -> Obj(s.map { (name, value) -> Str(name) to value }) }),
        explanation(true),
        provided(provided),
    )

    /**
     * The response of the Compile API: `{"result": {"queries": [...], "support": [...]}}`, as OPA's AST JSON. As in OPA,
     * `result` has no `queries` if the query is never true, and no `support` if there are no support modules.
     */
    fun compile(result: PartialResult): Response = respond(
        "result" to Obj.of(
            *listOfNotNull(
                result.queriesJson().takeIf { it.isNotEmpty() }?.let { "queries" to Arr(it) },
                result.supportJson().takeIf { it.isNotEmpty() }?.let { "support" to Arr(it) },
            ).toTypedArray(),
        ),
    )

    /**
     * The explanation that the request asks for (see [Explanations]). As in OPA, the Data API gives only the `full`
     * explanation of an undefined document: [defined] is false.
     */
    private fun explanation(defined: Boolean) =
        options.explain?.takeIf { defined || it == Explanation.FULL }?.let { "explanation" to Explanations.value(it, trace.orEmpty(), options.pretty) }

    private fun provided(provided: ProvidedValues) = if (options.provided) "provided" to ProvidedJson.write(provided) else null

    /** The response with the [members] that are not null, and the metrics. With `pretty`, the JSON is indented. */
    private fun respond(vararg members: Pair<String, Value>?): Response {
        val parts = members.filterNotNull() + listOfNotNull(if (options.metrics) "metrics" to metrics.value() else null)
        return write(Obj.of(*parts.toTypedArray()), options.pretty)
    }

    /**
     * The provenance of a response, as OPA gives it: the version of the build and the revision of the bundle. rego4k
     * has no commit, timestamp or host name of a build, so these are empty.
     */
    private fun provenance(policy: HostedPolicy) = Obj.of(
        "version" to Str(VERSION),
        "build_commit" to Str(""),
        "build_timestamp" to Str(""),
        "build_hostname" to Str(""),
        "bundles" to Obj.of(policy.name.value to Obj.of("revision" to Str(policy.revision.orEmpty()))),
    )

    companion object {
        /** The version of this module, from the manifest of its jar, or empty if its classes are not in a jar. */
        private val VERSION: String = Responses::class.java.`package`.implementationVersion.orEmpty()

        /**
         * The response with the JSON [document]. If [pretty] is true, the JSON is indented by 2 spaces and ends with a
         * new line, as in OPA. OPA also ends the compact form with a new line. rego4k does not: a JSON reader ignores it.
         */
        fun write(document: Value, pretty: Boolean): Response {
            val body = if (pretty) JsonWriter.pretty(document, "", "  ") + "\n" else JsonWriter.write(document).toString()
            return Response(OK).header("Content-Type", "application/json").body(body)
        }
    }
}

/** The timers of the evaluation of a request, in nanoseconds, with OPA's names, for example `timer_rego_query_eval_ns`. */
@Rego4kVolatile class Metrics {
    private val start = System.nanoTime()
    private val timers = LinkedHashMap<String, Long>()

    /** The result of [block], and the time that it took in the timer with the [name]. */
    fun <T> timed(name: String, block: () -> T): T {
        val before = System.nanoTime()
        try {
            return block()
        } finally {
            timers[name] = System.nanoTime() - before
        }
    }

    /** The metrics: the timers, and `timer_server_handler_ns` since the start of the request. */
    fun value(): Value = Obj.of(
        *(timers.map { (name, nanos) -> name to Num(nanos) } + ("timer_server_handler_ns" to Num(System.nanoTime() - start))).toTypedArray(),
    )
}
