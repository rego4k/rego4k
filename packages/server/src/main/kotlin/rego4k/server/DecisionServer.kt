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
import org.http4k.core.Status.Companion.OK
import org.http4k.core.then
import org.http4k.core.with
import org.http4k.format.KondorJson
import org.http4k.lens.RequestKey
import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.decisions.Principal
import rego4k.decisions.Query
import rego4k.decisions.errors.DecisionException
import rego4k.decisions.signing.SigningKey
import rego4k.server.api.ApiResponses
import rego4k.server.api.DocumentPaths
import rego4k.server.api.describeData
import rego4k.server.api.dataRequest
import rego4k.server.api.document
import rego4k.server.api.documentPath
import rego4k.server.api.envelope
import rego4k.server.api.describeHealth
import rego4k.server.api.describeQuery
import rego4k.server.api.queryRequest
import rego4k.server.api.errors.ApiError
import rego4k.server.api.errors.ApiErrors
import rego4k.server.api.describeSigned
import rego4k.server.policies.HostedPolicy
import rego4k.values.Obj

/**
 * An http4k server that hosts the policy of a bundle, as OPA's server does, and signs decisions with [signingKey].
 * It serves these parts of OPA's REST API, with OPA's shapes of requests, responses and errors:
 * - `GET /health`: `{}`.
 * - `POST /v1/data/{path}` (and `POST /v1/data`) with the body `{"input": ...}`: `{"result": ...}`, or `{}` if the
 *   document is undefined.
 * - `POST /v1/query` with the body `{"query": "...", "input": ...}`: `{"result": [...]}` with the bindings of each solution.
 *
 * `POST /v1/signed/data/{path}` (and `POST /v1/signed/data`) takes the body of the Data API, and gives a signed decision:
 * a DSSE envelope with an in-toto Statement (see `Decision`). The decision names the [principal] of the request.
 *
 * The routes are an http4k contract with typed lenses. `GET /openapi.json` is its OpenAPI description.
 *
 * The server does not authenticate requests. [authentication] is the filter of the application. It examines each
 * request, rejects a request that it does not trust, and sets the [principal] of a request that it accepts. The server
 * trusts the principal that the filter sets.
 *
 * [bundle] reads the bundle. The server reads it one time now, and again at each [reload]. [rego] has the builtins and
 * the `InstantSource` of the timestamps. If [signImpure] is false, the server does not sign a decision whose query
 * called an impure builtin, because nobody can reproduce it.
 */
class DecisionServer(
    private val bundle: () -> Bundle,
    private val rego: Rego,
    private val signingKey: SigningKey,
    authentication: Filter,
    private val signImpure: Boolean = false,
) : HttpHandler {
    @Volatile
    private var hosted = host()

    private val api = contract {
        renderer = OpenApi3(
            ApiInfo("rego4k server", "1", "A part of OPA's REST API, and signed decisions"),
            KONDOR,
            // The schema of a body comes from the JSON of its example.
            apiRenderer = OpenApi3ApiRenderer(KONDOR),
            errorResponseRenderer = ApiErrors,
        )
        descriptionPath = "/openapi.json"
        routes += "/health" meta { describeHealth() } bindContract GET to { _: Request -> Response(OK).with(document of Obj.EMPTY) }
        routes += "/v1/data" meta { describeData() } bindContract POST to { request: Request -> data(request, "") }
        routes += "/v1/data" / documentPath meta { describeData() } bindContract POST to { path -> { request -> data(request, path) } }
        routes += "/v1/query" meta { describeQuery() } bindContract POST to ::query
        routes += "/v1/signed/data" meta { describeSigned() } bindContract POST to { request: Request -> signed(request, "") }
        routes += "/v1/signed/data" / documentPath meta { describeSigned() } bindContract POST to { path -> { request -> signed(request, path) } }
    }

    // The contract matches a route before its filters, so the path of the document is joined before the contract.
    private val routes = authentication.then(ApiErrors.filter).then { request -> api(DocumentPaths.joined(request)) }

    override fun invoke(request: Request): Response = routes(request)

    /**
     * Reads the bundle again and hosts its policy. If the bundle cannot be read or compiled, this function throws the
     * error, and the server keeps the policy that it has.
     */
    fun reload() {
        hosted = host()
    }

    private fun host() = HostedPolicy(bundle(), rego, signingKey, pure = !signImpure)

    private fun data(request: Request, path: String): Response {
        val input = dataRequest(request).input
        return Response(OK).with(document of ApiResponses.data(hosted.output(Query.Entrypoint(path), input), inputMissing = input == null))
    }

    private fun query(request: Request): Response {
        val body = queryRequest(request)
        return Response(OK).with(document of ApiResponses.query(hosted.solutions(body.query, body.input)))
    }

    private fun signed(request: Request, path: String): Response {
        val input = dataRequest(request).input
            ?: throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "the request has no input, and a signed decision needs one")
        val principal = principal(request)
            ?: throw ApiError(INTERNAL_SERVER_ERROR, ApiError.INTERNAL, "the authentication filter gave the request no principal")
        val signed = try {
            hosted.sign(Query.Entrypoint(path), input, principal)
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
    }
}

/** The JSON of the OpenAPI description. */
private val KONDOR = KondorJson()
