package rego4k.server.signing

import org.http4k.contract.bindContract
import org.http4k.contract.div
import org.http4k.contract.meta
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.INTERNAL_SERVER_ERROR
import org.http4k.core.Status.Companion.OK
import org.http4k.core.with
import org.http4k.lens.RequestKey
import rego4k.signing.verifier.Principal
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.bundles.BundleName
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.signer.SigningKey
import rego4k.server.ServerModule
import rego4k.server.api.DocumentPaths
import rego4k.server.api.bundleName
import rego4k.server.api.documentPath
import rego4k.server.api.errors.ApiError
import rego4k.server.bundles.HostedBundles
import rego4k.server.signing.inputs.SignedInputs
import java.time.InstantSource

/**
 * The module `signing`: signed decisions for the bundles of a [HostedBundles].
 *
 * `POST /v1/signed/data/{path}` (and `POST /v1/signed/data`) takes the body of the Data API, and gives a signed
 * decision: a DSSE envelope with an in-toto Statement (see `Decision`). The decision names the [principal] of the
 * request and the bundle. `/bundles/{name}/v1/signed/data/{path}` is the same route for the bundle with the name.
 * The body can also hold `signedInput`, the input as an upstream signed it (see [SignedInputs]). The query parameter
 * `include` asks for the values of the input, the data or the policy source in the decision (see [Inclusions]).
 */
object SignedDecisions {
    /**
     * The security principal of the system that sent a request. The authentication filter of the application sets
     * it on each request that it accepts, for example `request.with(SignedDecisions.principal of Principal(iss, sub))`.
     * The module trusts the principal that the filter sets.
     */
    @JvmField
    val principal = RequestKey.optional<Principal>("rego4k.principal")

    /**
     * The module that signs the decisions of the [bundles] with the [signingKey].
     *
     * If [dangerouslySignImpureDecisions] is true, the module also signs a decision whose query called an impure builtin,
     * for example `http.send`, with no record of the calls (see [Inclusions.dangerouslyAllowCallsInAttestations]). Nobody
     * can evaluate such a query again and get the same facts. Thus an auditor cannot
     * find a wrong output, for example after another service gave a false response. Turn it on only if the readers of
     * the decisions trust the server and those services, and do not need to reproduce the output.
     *
     * If [signedInputs] is not null, the module verifies the signed input of a request, and the decision holds it. If
     * it is null, the module ignores a signed input. The [inclusions] say which values a decision can include. By
     * default, a decision includes no values.
     */
    @JvmStatic
    @JvmOverloads
    fun module(
        bundles: HostedBundles,
        signingKey: SigningKey,
        dangerouslySignImpureDecisions: Boolean = false,
        signedInputs: SignedInputs? = null,
        inclusions: Inclusions = Inclusions(),
    ): ServerModule =
        ServerModule(
            "signing",
            Routes(Signers(bundles, signingKey, pure = !dangerouslySignImpureDecisions, recordCalls = inclusions.dangerouslyAllowCallsInAttestations), signedInputs, inclusions, bundles.rego.clock).routes,
            DocumentPaths.joined("/v1/signed/data"),
        )

    private class Routes(private val signers: Signers, private val signedInputs: SignedInputs?, private val inclusions: Inclusions, private val clock: InstantSource) {
        val routes = listOf(
            "/v1/signed/data" meta { describeSigned() } bindContract POST to { request: Request -> signed(HostedBundles.DEFAULT, request, "") },
            "/v1/signed/data" / documentPath meta { describeSigned() } bindContract POST to { path -> { request -> signed(HostedBundles.DEFAULT, request, path) } },
            // A fixed part of a path is a parameter of the function.
            "/bundles" / bundleName / "v1" / "signed" / "data" meta { describeSigned() } bindContract POST to
                { name, _, _, _ -> { request -> signed(name, request, "") } },
            "/bundles" / bundleName / "v1" / "signed" / "data" / documentPath meta { describeSigned() } bindContract POST to
                { name, _, _, _, path -> { request -> signed(name, request, path) } },
        )

        private fun signed(name: BundleName, request: Request, path: String): Response {
            val body = signedDataRequest(request)
            val included = inclusions.of(include(request))
            val input = body.input
                ?: throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, "the request has no input, and a signed decision needs one")
            val principal = principal(request)
                ?: throw ApiError(INTERNAL_SERVER_ERROR, ApiError.INTERNAL, "the authentication filter gave the request no principal")
            val entrypoint = Query.Entrypoint(path)
            val signedInput = signedInputs?.verify(body.signedInput, input, entrypoint, clock.instant())
            val signed = try {
                signers.sign(name, entrypoint, input, principal, signedInput, included)
            } catch (e: DecisionException) {
                throw ApiError(INTERNAL_SERVER_ERROR, ApiError.INTERNAL, e.message)
            }
            return Response(OK).with(envelope of signed.envelope)
        }
    }
}
