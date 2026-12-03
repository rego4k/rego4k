package rego4k.server.shaking.api

import org.http4k.contract.ContractRoute
import org.http4k.contract.bindContract
import org.http4k.contract.div
import org.http4k.contract.meta
import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.OK
import org.http4k.core.with
import rego4k.bundles.errors.BundleException
import rego4k.bundles.shaking.dryruns.shakeDryRun
import rego4k.server.api.bundleName
import rego4k.server.api.errors.ApiError
import rego4k.server.bundles.HostedBundles
import rego4k.signing.verifier.bundles.BundleName

/**
 * The routes of the dry run of tree shaking for the [bundles]:
 * - `GET /v1/shaking?entrypoint=authz/allow` for the default bundle;
 * - `GET /bundles/{name}/v1/shaking?entrypoint=authz/allow` for the bundle with the name.
 *
 * Give the parameter `entrypoint` one time for each entrypoint. The response is a [DryRunBody]. A bundle that the server
 * does not have gives 404. A request with no entrypoint, or with an entrypoint that has no rules and no data, gives 400.
 */
class DryRunRoutes(private val bundles: HostedBundles) {
    val routes: List<ContractRoute> = listOf(
        "/v1/shaking" meta { describeDryRun() } bindContract GET to { request: Request -> dryRun(HostedBundles.DEFAULT, request) },
        // A fixed part of a path is a parameter of the function.
        "/bundles" / bundleName / "v1" / "shaking" meta { describeDryRun() } bindContract GET to { name, _, _ -> { request -> dryRun(name, request) } },
    )

    private fun dryRun(name: BundleName, request: Request): Response {
        val bundle = bundles.policy(name)?.bundle ?: throw ApiError.noBundle(name)
        val entrypoints = entrypoints(request)
        val dryRun = try {
            bundle.shakeDryRun(bundles.rego, *entrypoints.toTypedArray())
        } catch (e: BundleException) {
            throw ApiError(BAD_REQUEST, ApiError.INVALID_PARAMETER, e.message.orEmpty())
        }
        return Response(OK).with(dryRunBody of DryRunBody.of(name, entrypoints, dryRun))
    }
}
