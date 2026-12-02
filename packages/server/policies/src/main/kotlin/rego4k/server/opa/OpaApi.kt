package rego4k.server.opa

import org.http4k.contract.bindContract
import org.http4k.contract.div
import org.http4k.contract.meta
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.core.with
import rego4k.decisions.Query
import rego4k.decisions.bundles.BundleName
import rego4k.evaluator.QueryResult
import rego4k.server.ServerModule
import rego4k.server.api.DocumentPaths
import rego4k.server.api.bundleName
import rego4k.server.api.dataRequest
import rego4k.server.api.document
import rego4k.server.api.documentPath
import rego4k.server.api.errors.ApiError
import rego4k.server.api.queryRequest
import rego4k.server.bundles.HostedBundles
import rego4k.server.bundles.HostedPolicy
import rego4k.values.Obj

/**
 * The module `policies`: OPA's REST API for the bundles of a [HostedBundles], with OPA's shapes of requests, responses
 * and errors.
 * - `GET /health`: `{}`.
 * - `POST /v1/data/{path}` (and `POST /v1/data`) with the body `{"input": ...}`: `{"result": ...}`, or `{}` if the
 *   document is undefined.
 * - `POST /v1/query` with the body `{"query": "...", "input": ...}`: `{"result": [...]}` with the bindings of each solution.
 * - With the query parameter `provided=true`, a response of the Data API or the Query API also has `provided`: the
 *   provided values that the query read, in the form of a signed decision. OPA has no such parameter, and ignores it.
 *
 * These routes serve the default bundle. `/bundles/{name}` is the same API for the bundle with the
 * name, for example `POST /bundles/billing/v1/data/{path}`. Thus an OPA client with the base URL `/bundles/billing`
 * gets that bundle. `GET /bundles` lists the bundles.
 */
object OpaApi {
    /** The module with the routes of OPA's REST API for the [bundles]. */
    fun module(bundles: HostedBundles): ServerModule = ServerModule("policies", Routes(bundles).routes, DocumentPaths.joined("/v1/data"))

    private class Routes(private val bundles: HostedBundles) {
        val routes = listOf(
            "/health" meta { describeHealth() } bindContract GET to { _: Request -> Response(OK).with(document of Obj.EMPTY) },
            "/bundles" meta { describeBundles() } bindContract GET to { _: Request -> Response(OK).with(bundleList of list()) },

            // The default bundle, at the paths of OPA's API
            "/v1/data" meta { describeData() } bindContract POST to { request: Request -> data(HostedBundles.DEFAULT, request, "") },
            "/v1/data" / documentPath meta { describeData() } bindContract POST to { path -> { request -> data(HostedBundles.DEFAULT, request, path) } },
            "/v1/query" meta { describeQuery() } bindContract POST to { request: Request -> query(HostedBundles.DEFAULT, request) },

            // Each bundle, at the paths of OPA's API after /bundles/{name}. A fixed part of a path is a parameter of the function.
            "/bundles" / bundleName / "v1" / "data" meta { describeData() } bindContract POST to
                { name, _, _ -> { request -> data(name, request, "") } },
            "/bundles" / bundleName / "v1" / "data" / documentPath meta { describeData() } bindContract POST to
                { name, _, _, path -> { request -> data(name, request, path) } },
            "/bundles" / bundleName / "v1" / "query" meta { describeQuery() } bindContract POST to
                { name, _, _ -> { request -> query(name, request) } },
        )

        private fun list() = BundleList(bundles.policies.map { BundleSummary(it.name.value, it.revision, it.hash) })

        private fun data(name: BundleName, request: Request, path: String): Response {
            val input = dataRequest(request).input
            val query = Query.Entrypoint(path)
            val result = policy(name).result(query.source, input)
            return Response(OK).with(document of ApiResponses.data(query.output(result.solutions), inputMissing = input == null, provided(request, result)))
        }

        private fun query(name: BundleName, request: Request): Response {
            val body = queryRequest(request)
            val result = policy(name).result(body.query, body.input)
            return Response(OK).with(document of ApiResponses.query(result.solutions, provided(request, result)))
        }

        /** The provided values that the query of [result] read, if the [request] asks for them, or else null. */
        private fun provided(request: Request, result: QueryResult) = result.provided.takeIf { providedRequested(request) }

        private fun policy(name: BundleName): HostedPolicy = bundles.policy(name) ?: throw ApiError.noBundle(name)
    }
}
