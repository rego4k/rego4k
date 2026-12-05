package rego4k.server.opa

import org.http4k.core.Status.Companion.BAD_REQUEST
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Var
import rego4k.errors.RegoException
import rego4k.server.api.compileRequest
import org.http4k.contract.ContractRoute
import org.http4k.contract.bindContract
import org.http4k.contract.div
import org.http4k.contract.meta
import org.http4k.core.Method.DELETE
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Method.PUT
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.INTERNAL_SERVER_ERROR
import org.http4k.core.Status.Companion.OK
import org.http4k.core.with
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.bundles.BundleName
import rego4k.server.ServerModule
import rego4k.server.api.DocumentPaths
import rego4k.server.api.UnsafeBuiltins
import rego4k.server.api.bundleName
import rego4k.server.api.dataRequest
import rego4k.server.api.document
import rego4k.server.api.documentPath
import rego4k.server.api.errors.ApiError
import rego4k.server.api.queryRequest
import rego4k.server.bundles.HostedBundles
import rego4k.server.bundles.HostedPolicy
import rego4k.values.Obj
import rego4k.evaluator.tracers.Tracer
import rego4k.values.Value

/**
 * The module `policies`: OPA's REST API for the [HostedBundles], with OPA's shapes of requests, responses and errors.
 * - `GET /health`: `{}`. rego4k reads each bundle before it serves, so it is always healthy.
 * - The Data API: `POST /v1/data/{path}` with the body `{"input": ...}`, and `GET /v1/data/{path}?input=...`. The
 *   response is `{"result": ...}`, or `{}` if the document is undefined.
 * - The Query API: `POST /v1/query` with the body `{"query": "...", "input": ...}`, and `GET /v1/query?q=...`. The
 *   response is `{"result": [...]}` with the bindings of each solution.
 * - The Compile API: `POST /v1/compile` with the body `{"query": "...", "input": ..., "unknowns": [...], "options": {...}}`.
 *   The response is `{"result": {"queries": [...], "support": [...]}}`, the partial evaluation of the query (see [compile]).
 * - The Policy API, read only: `GET /v1/policies` and `GET /v1/policies/{id}`. A write gets OPA's error (see [Policies]).
 * - A query of the Query API or the Compile API cannot use an unsafe builtin (see [UnsafeBuiltins]).
 * - The parameters of OPA: `pretty`, `metrics`, `instrument`, `provenance` and `strict-builtin-errors` (see
 *   [Options]), and `explain` (see [Explanations]). With `provided=true`, a response of the Data API or
 *   the Query API also has the provided values that the query read. OPA has no such parameter, and ignores it.
 *
 * These routes serve the default bundle. `/bundles/{name}` is the same API for the bundle with the name, for example
 * `POST /bundles/billing/v1/data/{path}`. Thus an OPA client with the base URL `/bundles/billing` gets that bundle.
 * `GET /bundles` lists the bundles.
 */
object OpaApi {
    /**
     * The module with the routes of OPA's REST API for the [bundles]. The Query API and the Compile API reject a query
     * of a client that uses an [unsafeBuiltins], `http.send` by default (see [UnsafeBuiltins]). To let a trusted caller
     * call `http.send`, give `UnsafeBuiltins.DANGEROUSLY_ALLOW_ALL`, and first read the danger that it documents.
     */
    @JvmStatic
    @JvmOverloads
    fun module(bundles: HostedBundles, unsafeBuiltins: UnsafeBuiltins = UnsafeBuiltins()): ServerModule =
        ServerModule("policies", Routes(bundles, unsafeBuiltins).all, DocumentPaths.joined("/v1/data", "/v1/policies"))

    private class Routes(private val bundles: HostedBundles, private val unsafeBuiltins: UnsafeBuiltins) {
        private val default = HostedBundles.DEFAULT

        val all: List<ContractRoute> = listOf(
            "/health" meta { describeHealth() } bindContract GET to { _: Request -> Response(OK).with(document of Obj.EMPTY) },
            "/bundles" meta { describeBundles() } bindContract GET to { _: Request -> Response(OK).with(bundleList of list()) },

            // The default bundle, at the paths of OPA's API
            "/v1/data" meta { describeDataPost() } bindContract POST to { request: Request -> postData(default, request, "") },
            "/v1/data" meta { describeDataGet() } bindContract GET to { request: Request -> getData(default, request, "") },
            "/v1/data" / documentPath meta { describeDataPost() } bindContract POST to { path -> { request -> postData(default, request, path) } },
            "/v1/data" / documentPath meta { describeDataGet() } bindContract GET to { path -> { request -> getData(default, request, path) } },
            "/v1/query" meta { describeQueryPost() } bindContract POST to { request: Request -> postQuery(default, request) },
            "/v1/query" meta { describeQueryGet() } bindContract GET to { request: Request -> getQuery(default, request) },
            "/v1/compile" meta { describeCompilePost() } bindContract POST to { request: Request -> compile(default, request) },
            "/v1/policies" meta { describePolicies() } bindContract GET to { request: Request -> Policies.list(policy(default), request) },
            "/v1/policies" / policyId meta { describePolicy() } bindContract GET to { id -> { request -> Policies.get(policy(default), id, request) } },
            "/v1/policies" / policyId meta { describePolicyPut() } bindContract PUT to { _ -> { _: Request -> Policies.put(policy(default)) } },
            "/v1/policies" / policyId meta { describePolicyDelete() } bindContract DELETE to { id -> { _: Request -> Policies.delete(policy(default), id) } },

            // Each bundle, at the paths of OPA's API after /bundles/{name}. A fixed part of a path is a parameter of the function.
            "/bundles" / bundleName / "v1" / "data" meta { describeDataPost() } bindContract POST to
                { name, _, _ -> { request -> postData(name, request, "") } },
            "/bundles" / bundleName / "v1" / "data" meta { describeDataGet() } bindContract GET to
                { name, _, _ -> { request -> getData(name, request, "") } },
            "/bundles" / bundleName / "v1" / "data" / documentPath meta { describeDataPost() } bindContract POST to
                { name, _, _, path -> { request -> postData(name, request, path) } },
            "/bundles" / bundleName / "v1" / "data" / documentPath meta { describeDataGet() } bindContract GET to
                { name, _, _, path -> { request -> getData(name, request, path) } },
            "/bundles" / bundleName / "v1" / "query" meta { describeQueryPost() } bindContract POST to
                { name, _, _ -> { request -> postQuery(name, request) } },
            "/bundles" / bundleName / "v1" / "query" meta { describeQueryGet() } bindContract GET to
                { name, _, _ -> { request -> getQuery(name, request) } },
            "/bundles" / bundleName / "v1" / "compile" meta { describeCompilePost() } bindContract POST to
                { name, _, _ -> { request -> compile(name, request) } },
            "/bundles" / bundleName / "v1" / "policies" meta { describePolicies() } bindContract GET to
                { name, _, _ -> { request -> Policies.list(policy(name), request) } },
            "/bundles" / bundleName / "v1" / "policies" / policyId meta { describePolicy() } bindContract GET to
                { name, _, _, id -> { request -> Policies.get(policy(name), id, request) } },
            "/bundles" / bundleName / "v1" / "policies" / policyId meta { describePolicyPut() } bindContract PUT to
                { name, _, _, _ -> { _ -> Policies.put(policy(name)) } },
            "/bundles" / bundleName / "v1" / "policies" / policyId meta { describePolicyDelete() } bindContract DELETE to
                { name, _, _, id -> { _ -> Policies.delete(policy(name), id) } },
        )

        private fun list() = BundleList(bundles.policies.map { BundleSummary(it.name.value, it.revision, it.hash) })

        /** The `POST` form of the Data API: the input is in the body. With no input, OPA adds a warning. */
        private fun postData(name: BundleName, request: Request, path: String): Response {
            val responses = Responses(Options(request))
            val input = responses.metrics.timed("timer_rego_input_parse_ns") { dataRequest(request).input }
            return data(name, path, input, inputMissing = input == null, responses)
        }

        /** The `GET` form of the Data API: the input is the last parameter `input`. With no input, OPA gives no warning. */
        private fun getData(name: BundleName, request: Request, path: String): Response {
            val responses = Responses(Options(request))
            val input = responses.metrics.timed("timer_rego_input_parse_ns") { inputParameter(request)?.lastOrNull() }
            return data(name, path, input, inputMissing = false, responses)
        }

        private fun data(name: BundleName, path: String, input: Value?, inputMissing: Boolean, responses: Responses): Response {
            val policy = policy(name)
            val query = Query.Entrypoint(path)
            val result = evaluate(policy, query.source, input, responses)
            return responses.data(query.output(result.solutions), inputMissing, result.provided, policy)
        }

        private fun postQuery(name: BundleName, request: Request): Response {
            val body = queryRequest(request)
            return query(name, request, body.query, body.input)
        }

        /** The `GET` form of the Query API. OPA reads only the parameter `q`, and no input. */
        private fun getQuery(name: BundleName, request: Request): Response {
            val text = queryParameter(request)?.lastOrNull() ?: throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "missing parameter 'q'")
            if (text.isEmpty()) throw ApiError(INTERNAL_SERVER_ERROR, ApiError.INTERNAL, "cannot evaluate empty query")
            return query(name, request, text, null)
        }

        private fun query(name: BundleName, request: Request, text: String, input: Value?): Response {
            val responses = Responses(Options(request))
            unsafeBuiltins.check(bundles.rego.parser.parseQuery(text))
            val result = evaluate(policy(name), text, input, responses)
            return responses.query(result.solutions, result.provided)
        }

        /**
         * The Compile API: the partial evaluation of the query of the body, as OPA's `v1CompilePost`. The errors are
         * OPA's errors: a parse error of the query or of an unknown is 400, a compile error is 400 with the message
         * `error(s) occurred while compiling module(s)`, and a parse error of `disableInlining` is 500. OPA stops with a
         * panic for an unknown that is not a ref. rego4k gives 400. The partial evaluator has no trace, so the response
         * has no explanation.
         */
        private fun compile(name: BundleName, request: Request): Response {
            val responses = Responses(Options(request))
            val body = responses.metrics.timed("timer_rego_query_parse_ns") { compileRequest(request) }
            val query = if (body.query.isBlank()) emptyList() else bundles.rego.parser.parseQuery(body.query)
            if (query.isEmpty()) throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "missing required 'query' value")
            body.unknowns?.forEach { ref(it) { message -> ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "error(s) occurred while parsing unknowns: $message") } }
            body.options.disableInlining.forEach { ref(it) { message -> ApiError(INTERNAL_SERVER_ERROR, ApiError.INTERNAL, message) } }
            val result = try {
                unsafeBuiltins.check(query)
                responses.metrics.timed("timer_rego_partial_eval_ns") { policy(name).partial(body.query, body.input, body.unknowns ?: listOf("input"), body.options) }
            } catch (e: RegoException) {
                if (e.code.startsWith("rego_") && e.code != RegoException.PARSE) {
                    throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "error(s) occurred while compiling module(s)", e.errors)
                }
                throw e
            }
            return responses.compile(result)
        }

        /** Examines that the [text] is a ref, as OPA parses it. If not, it throws the [error] with the message. */
        private fun ref(text: String, error: (String) -> ApiError) {
            val term = try {
                (bundles.rego.parser.parseQuery(text).singleOrNull()?.kind as? TermExpr)?.term
            } catch (e: RegoException) {
                throw error("failed to parse term: ${e.report}")
            }
            if (term !is Ref && term !is Var) throw error("expected ref but got $text")
        }

        /** The result of the Rego [query] with [input], with the timers of the compile and of the evaluation. */
        private fun evaluate(policy: HostedPolicy, query: String, input: Value?, responses: Responses) =
            responses.metrics.timed("timer_rego_query_compile_ns") { policy.prepare(query) }.let { prepared ->
                val tracer = responses.trace?.let { events -> Tracer { events += it } }
                responses.metrics.timed("timer_rego_query_eval_ns") { prepared.result(input, policy.data, responses.options.strictBuiltinErrors, tracer = tracer) }
            }

        private fun policy(name: BundleName): HostedPolicy = bundles.policy(name) ?: throw ApiError.noBundle(name)
    }
}
