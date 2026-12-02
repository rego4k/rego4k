package rego4k.server

import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.INTERNAL_SERVER_ERROR
import org.http4k.core.then
import org.http4k.lens.RequestKey
import org.http4k.routing.bind
import org.http4k.routing.path
import org.http4k.routing.routes
import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.decisions.Principal
import rego4k.decisions.Query
import rego4k.decisions.errors.DecisionException
import rego4k.decisions.signing.SigningKey
import rego4k.errors.RegoException
import rego4k.server.api.ApiError
import rego4k.server.api.ApiResponses
import rego4k.server.api.RequestBodies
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

    private val routes = authentication.then(
        routes(
            "/health" bind GET to { ApiResponses.ok(Obj.EMPTY) },
            "/v1/data" bind POST to { data(it, "") },
            "/v1/data/{path:.*}" bind POST to { data(it, it.path("path").orEmpty()) },
            "/v1/query" bind POST to ::query,
            "/v1/signed/data" bind POST to { signed(it, "") },
            "/v1/signed/data/{path:.*}" bind POST to { signed(it, it.path("path").orEmpty()) },
        ),
    )

    override fun invoke(request: Request): Response = routes(request)

    /**
     * Reads the bundle again and hosts its policy. If the bundle cannot be read or compiled, this function throws the
     * error, and the server keeps the policy that it has.
     */
    fun reload() {
        hosted = host()
    }

    private fun host() = HostedPolicy(bundle(), rego, signingKey, pure = !signImpure)

    private fun data(request: Request, path: String): Response = answer {
        val input = RequestBodies.input(request.bodyString())
        ApiResponses.data(hosted.output(Query.Entrypoint(path), input), inputMissing = input == null)
    }

    private fun query(request: Request): Response = answer {
        val (query, input) = RequestBodies.query(request.bodyString())
        ApiResponses.query(hosted.solutions(query, input))
    }

    private fun signed(request: Request, path: String): Response = answer {
        val input = RequestBodies.input(request.bodyString())
            ?: throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "the request has no input, and a signed decision needs one")
        val principal = principal(request)
            ?: throw ApiError(INTERNAL_SERVER_ERROR, ApiError.INTERNAL, "the authentication filter gave the request no principal")
        try {
            ApiResponses.envelope(hosted.sign(Query.Entrypoint(path), input, principal).envelope)
        } catch (e: DecisionException) {
            throw ApiError(INTERNAL_SERVER_ERROR, ApiError.INTERNAL, e.message)
        }
    }

    /** The response of [handle], or the response of its error as OPA gives it. */
    private fun answer(handle: () -> Response): Response = try {
        handle()
    } catch (e: ApiError) {
        ApiResponses.error(e)
    } catch (e: RegoException) {
        ApiResponses.error(ApiError.of(e))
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
