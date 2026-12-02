package rego4k.server

import org.http4k.contract.bindContract
import org.http4k.contract.contract
import org.http4k.contract.div
import org.http4k.contract.meta
import org.http4k.contract.openapi.ApiInfo
import org.http4k.contract.openapi.v3.OpenApi3
import org.http4k.contract.openapi.v3.OpenApi3ApiRenderer
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.INTERNAL_SERVER_ERROR
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.http4k.core.then
import org.http4k.core.with
import org.http4k.format.KondorJson
import org.http4k.lens.RequestKey
import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.decisions.Principal
import rego4k.decisions.Query
import rego4k.decisions.bundles.BundleName
import rego4k.decisions.errors.DecisionException
import rego4k.decisions.signing.SigningKey
import rego4k.evaluator.QueryResult
import rego4k.server.api.ApiResponses
import rego4k.server.api.BundleList
import rego4k.server.api.BundleSummary
import rego4k.server.api.DocumentPaths
import rego4k.server.api.bundleList
import rego4k.server.api.bundleName
import rego4k.server.api.dataRequest
import rego4k.server.api.describeBundles
import rego4k.server.api.describeData
import rego4k.server.api.describeHealth
import rego4k.server.api.describeQuery
import rego4k.server.api.describeSigned
import rego4k.server.api.document
import rego4k.server.api.documentPath
import rego4k.server.api.envelope
import rego4k.server.api.errors.ApiError
import rego4k.server.api.errors.ApiErrors
import rego4k.server.api.providedRequested
import rego4k.server.api.queryRequest
import rego4k.server.policies.HostedBundle
import rego4k.values.Obj

/**
 * An http4k server that hosts the policies of bundles, as OPA's server does, and signs decisions with [signingKey].
 *
 * [bundle] reads the default bundle, and [bundles] read the other bundles, each under its name. The server serves the
 * default bundle at the paths of OPA's REST API, with OPA's shapes of requests, responses and errors:
 * - `GET /health`: `{}`.
 * - `POST /v1/data/{path}` (and `POST /v1/data`) with the body `{"input": ...}`: `{"result": ...}`, or `{}` if the
 *   document is undefined.
 * - `POST /v1/query` with the body `{"query": "...", "input": ...}`: `{"result": [...]}` with the bindings of each solution.
 * - With the query parameter `provided=true`, a response of the Data API or the Query API also has `provided`: the
 *   provided values that the query read, in the form of a signed decision. OPA has no such parameter, and ignores it.
 * - `POST /v1/signed/data/{path}` (and `POST /v1/signed/data`) takes the body of the Data API, and gives a signed
 *   decision: a DSSE envelope with an in-toto Statement (see `Decision`). The decision names the [principal] of the
 *   request and the bundle.
 *
 * `/bundles/{name}` is the same API for the bundle with the name, for example `POST /bundles/billing/v1/data/{path}`.
 * Thus an OPA client with the base URL `/bundles/billing` gets that bundle. `GET /bundles` lists the bundles. The default
 * bundle has the name [DEFAULT_BUNDLE].
 *
 * The routes are an http4k contract with typed lenses. `GET /openapi.json` is its OpenAPI description.
 *
 * The server does not authenticate requests. [authentication] is the filter of the application. It examines each
 * request, rejects a request that it does not trust, and sets the [principal] of a request that it accepts. The server
 * trusts the principal that the filter sets.
 *
 * The server reads each bundle one time now, and again at each [reload] of its name. [rego] compiles all the bundles,
 * and has the builtins and the `InstantSource` of the timestamps. Give it a `RegoCache`. If [signImpure] is false, the
 * server does not sign a decision whose query called an impure builtin, because nobody can reproduce it.
 */
class DecisionServer(
    bundle: () -> Bundle,
    val rego: Rego,
    signingKey: SigningKey,
    val authentication: Filter,
    signImpure: Boolean = false,
    bundles: Map<BundleName, () -> Bundle> = emptyMap(),
) : HttpHandler {
    init {
        require(DEFAULT_BUNDLE !in bundles) { "the name $DEFAULT_BUNDLE is the name of the default bundle" }
    }

    private val hosted = (mapOf(DEFAULT_BUNDLE to bundle) + bundles).mapValues { (name, read) -> HostedBundle(name, read, rego, signingKey, pure = !signImpure) }

    private val api = contract {
        renderer = OpenApi3(
            ApiInfo("rego4k server", "1", "A part of OPA's REST API for each bundle, and signed decisions"),
            KONDOR,
            // The schema of a body comes from the JSON of its example.
            apiRenderer = OpenApi3ApiRenderer(KONDOR),
            errorResponseRenderer = ApiErrors,
        )
        descriptionPath = "/openapi.json"
        routes += "/health" meta { describeHealth() } bindContract GET to { _: Request -> Response(OK).with(document of Obj.EMPTY) }
        routes += "/bundles" meta { describeBundles() } bindContract GET to { _: Request -> Response(OK).with(bundleList of list()) }

        // The default bundle, at the paths of OPA's API
        routes += "/v1/data" meta { describeData() } bindContract POST to { request: Request -> data(DEFAULT_BUNDLE, request, "") }
        routes += "/v1/data" / documentPath meta { describeData() } bindContract POST to { path -> { request -> data(DEFAULT_BUNDLE, request, path) } }
        routes += "/v1/query" meta { describeQuery() } bindContract POST to { request: Request -> query(DEFAULT_BUNDLE, request) }
        routes += "/v1/signed/data" meta { describeSigned() } bindContract POST to { request: Request -> signed(DEFAULT_BUNDLE, request, "") }
        routes += "/v1/signed/data" / documentPath meta { describeSigned() } bindContract POST to { path -> { request -> signed(DEFAULT_BUNDLE, request, path) } }

        // Each bundle, at the paths of OPA's API after /bundles/{name}. A fixed part of a path is a parameter of the function.
        routes += "/bundles" / bundleName / "v1" / "data" meta { describeData() } bindContract POST to
            { name, _, _ -> { request -> data(name, request, "") } }
        routes += "/bundles" / bundleName / "v1" / "data" / documentPath meta { describeData() } bindContract POST to
            { name, _, _, path -> { request -> data(name, request, path) } }
        routes += "/bundles" / bundleName / "v1" / "query" meta { describeQuery() } bindContract POST to
            { name, _, _ -> { request -> query(name, request) } }
        routes += "/bundles" / bundleName / "v1" / "signed" / "data" meta { describeSigned() } bindContract POST to
            { name, _, _, _ -> { request -> signed(name, request, "") } }
        routes += "/bundles" / bundleName / "v1" / "signed" / "data" / documentPath meta { describeSigned() } bindContract POST to
            { name, _, _, _, path -> { request -> signed(name, request, path) } }
    }

    // The contract matches a route before its filters, so the path of the document is joined before the contract.
    private val routes = authentication.then(ApiErrors.filter).then { request -> api(DocumentPaths.joined(request)) }

    override fun invoke(request: Request): Response = routes(request)

    /**
     * Reads the bundle with the [name] again and hosts its policy. If the bundle cannot be read or compiled, this
     * function throws the error, and the bundle keeps the policy that it has. The other bundles do not change.
     */
    fun reload(name: BundleName = DEFAULT_BUNDLE) {
        (hosted[name] ?: throw IllegalArgumentException("the server has no bundle $name")).reload()
    }

    /** The bundle with the [name] that the server hosts now, or null if the server has no such bundle. */
    fun bundle(name: BundleName): Bundle? = hosted[name]?.policy?.bundle

    /** The name, the revision and the hash of each bundle that the server hosts now, as `GET /bundles` gives them. */
    fun bundles(): List<BundleSummary> = hosted.values.map { BundleSummary(it.name.value, it.policy.revision, it.policy.hash) }

    private fun list() = BundleList(bundles())

    /** The policy of the bundle with the [name]. If the server has no such bundle, this function throws an [ApiError] (404). */
    private fun policy(name: BundleName) =
        (hosted[name] ?: throw ApiError(NOT_FOUND, ApiError.NOT_FOUND, "the server has no bundle $name")).policy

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

    private fun signed(name: BundleName, request: Request, path: String): Response {
        val input = dataRequest(request).input
            ?: throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "the request has no input, and a signed decision needs one")
        val principal = principal(request)
            ?: throw ApiError(INTERNAL_SERVER_ERROR, ApiError.INTERNAL, "the authentication filter gave the request no principal")
        val signed = try {
            policy(name).sign(Query.Entrypoint(path), input, principal)
        } catch (e: DecisionException) {
            throw ApiError(INTERNAL_SERVER_ERROR, ApiError.INTERNAL, e.message)
        }
        return Response(OK).with(envelope of signed.envelope)
    }

    companion object {
        /**
         * The security principal of the system that sent a request. The authentication filter of the application sets
         * it on each request that it accepts, for example `request.with(DecisionServer.principal of Principal(iss, sub))`.
         */
        @JvmField
        val principal = RequestKey.optional<Principal>("rego4k.principal")

        /** The name of the default bundle: the bundle at the paths of OPA's API, for example `/v1/data`. */
        val DEFAULT_BUNDLE = BundleName("default")
    }
}

/** The JSON of the OpenAPI description. */
private val KONDOR = KondorJson()
