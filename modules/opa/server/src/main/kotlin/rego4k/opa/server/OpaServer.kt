package rego4k.opa.server

import rego4k.partial.PartialOptions
import rego4k.opa.OpaException
import rego4k.values.Bool
import org.http4k.core.HttpHandler
import org.http4k.core.Method.POST
import rego4k.bundles.Bundle
import rego4k.encodings.JsonWriter
import rego4k.opa.capabilities.DataResponse
import rego4k.opa.capabilities.EvalOptions
import rego4k.opa.capabilities.Evaluation
import rego4k.opa.capabilities.PartialEvaluation
import rego4k.opa.capabilities.PartialResponse
import rego4k.opa.capabilities.QueryResponse
import rego4k.opa.capabilities.WasmBuilding
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/**
 * The capabilities of OPA's REST API, through [http]: [Evaluation] with the Query API and the Data API, and
 * [PartialEvaluation] with the Compile API. [http] sends each request to the server, for example an OkHttp client with
 * the base URL of the server:
 * ```
 * val server = OpaServer(ClientFilters.SetBaseUriFrom(Uri.of("http://localhost:8181")).then(OkHttp()))
 * ```
 * The REST API cannot check, format, parse or build a bundle, and OPA's server cannot compile WebAssembly. [withWasm]
 * adds [WasmBuilding] from another engine, for example `Opa.cli()`.
 *
 * Before each call, [activation] gives the bundle of the call to the server, and after the call it removes the bundle.
 * A server holds one policy at a time, so the calls of one `OpaServer` run one after the other.
 *
 * OPA's Query API ignores the parameter `strict-builtin-errors`, so a builtin error in a query is undefined.
 */
class OpaServer @JvmOverloads constructor(private val http: HttpHandler, private val activation: BundleActivation = PolicyApiActivation(http)) : Evaluation, PartialEvaluation {
    /** `POST /v1/query`. With an explanation, the parameters `explain` and `pretty` ask for OPA's text of the trace. */
    override fun query(bundle: Bundle, query: String, input: Value?, options: EvalOptions): QueryResponse {
        val response = activated(bundle) { post("/v1/query" + parameters(options), body("query" to Str(query), "input" to input)) }
        val result = (response["result"] as Arr?)?.map { row -> (row as Obj).entries.associate { (name, value) -> (name as Str).value to value } }.orEmpty()
        return QueryResponse(result, explanation(response))
    }

    /** `POST /v1/data/{path}`. */
    override fun data(bundle: Bundle, path: String, input: Value?, options: EvalOptions): DataResponse {
        val response = activated(bundle) { post("/v1/data" + OpaHttp.path(path.split('/').filter { it.isNotEmpty() }) + parameters(options), body("input" to input)) }
        return DataResponse(response["result"], explanation(response))
    }

    /**
     * `POST /v1/compile`, with the [options] in the member `options` of the request. The Compile API has no shallow
     * inlining, so the option [PartialOptions.shallowInlining] throws an [OpaException].
     */
    override fun partial(bundle: Bundle, query: String, input: Value?, unknowns: List<String>, options: PartialOptions): PartialResponse {
        if (options.shallowInlining) throw OpaException("OPA's Compile API has no option for shallow inlining")
        val compileOptions = Obj.of("disableInlining" to Arr(options.disableInlining.map(::Str)), "nondeterministicBuiltins" to Bool(options.nondeterministicBuiltins))
        val request = body("query" to Str(query), "input" to input, "unknowns" to Arr(unknowns.map(::Str)), "options" to compileOptions)
        val response = activated(bundle) { post("/v1/compile", request) }
        val result = response["result"] as Obj?
        return PartialResponse((result?.get("queries") as Arr?)?.items.orEmpty(), (result?.get("support") as Arr?)?.items.orEmpty())
    }

    /** This server, with [wasm] for [WasmBuilding]. */
    fun withWasm(wasm: WasmBuilding): WithWasm = WithWasm(this, wasm)

    /** An [OpaServer] with the [WasmBuilding] of another engine, for example `Opa.cli()`. */
    class WithWasm(server: OpaServer, wasm: WasmBuilding) : Evaluation by server, PartialEvaluation by server, WasmBuilding by wasm

    /** The result of [call], while the server holds [bundle]. */
    private fun <T> activated(bundle: Bundle, call: () -> T): T = synchronized(this) { activation.activate(bundle).use { call() } }

    private fun post(path: String, body: Value): Obj = OpaHttp.send(http, POST, path, JsonWriter.write(body).toString()) as Obj

    /** The JSON object with the [members] that are not null. A null input is no input. */
    private fun body(vararg members: Pair<String, Value?>): Value =
        Obj(members.mapNotNull { (name, value) -> value?.let { Str(name) to it } })

    private fun parameters(options: EvalOptions): String {
        val parameters = listOfNotNull(
            "strict-builtin-errors=true".takeIf { options.strictBuiltinErrors },
            options.explain?.let { "explain=${it.text}&pretty=true" },
        )
        return if (parameters.isEmpty()) "" else "?" + parameters.joinToString("&")
    }

    /** The lines of the explanation. With `pretty`, OPA gives them as an array of strings. */
    private fun explanation(response: Obj): List<String> = (response["explanation"] as Arr?)?.map { (it as Str).value }.orEmpty()
}
