package rego4k.server

import org.http4k.contract.contract
import org.http4k.contract.openapi.ApiInfo
import org.http4k.contract.openapi.v3.OpenApi3
import org.http4k.contract.openapi.v3.OpenApi3ApiRenderer
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.then
import org.http4k.format.KondorJson
import rego4k.server.api.errors.ApiErrors

/**
 * An http4k server with the routes of its [modules], for example `OpaApi.module(bundles)`: OPA's REST API for the
 * hosted bundles. Each module adds its routes to the one contract of the server, and `GET /openapi.json` is the
 * OpenAPI description of all the routes.
 *
 * The server does not authenticate requests. [authentication] is the filter of the application. It examines each
 * request to each module, rejects a request that it does not trust, and can add facts to a request that it accepts,
 * for example the principal of a signed decision.
 *
 * The server gives OPA's error body for an `ApiError` or a `RegoException` that a route throws. A request that no
 * route matches gets 404 with no body.
 *
 * The routes start at `/`. To serve them below a path of a host application, use `Mount`.
 */
class DecisionServer(authentication: Filter, modules: List<ServerModule>) : HttpHandler {
    init {
        val names = modules.map { it.name }
        require(names.size == names.toSet().size) { "two modules of the server have the same name: $names" }
    }

    // The type HttpHandler matters: a filter in front of a RoutingHttpHandler runs only after the routing matched.
    private val api: HttpHandler = contract {
        renderer = OpenApi3(
            ApiInfo("rego4k server", "1", "The routes of the modules ${modules.joinToString { it.name }}"),
            KONDOR,
            // The schema of a body comes from the JSON of its example.
            apiRenderer = OpenApi3ApiRenderer(KONDOR),
            errorResponseRenderer = ApiErrors,
        )
        descriptionPath = "/openapi.json"
        routes += modules.flatMap { it.routes }
    }

    private val handler = modules.fold(authentication.then(ApiErrors.filter)) { filters, module -> filters.then(module.filter) }.then(api)

    override fun invoke(request: Request): Response = handler(request)
}

/** The JSON of the OpenAPI description. */
private val KONDOR = KondorJson()
