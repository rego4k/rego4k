package rego4k.server.api

import org.http4k.core.Filter
import org.http4k.core.Request

/**
 * The path of a document in a URI, for example `authz/allow` in `/v1/data/authz/allow` and in
 * `/bundles/billing/v1/data/authz/allow`. A contract route matches a fixed number of segments, but the path of a
 * document has any number of parts. Thus [joined] joins the parts into one segment, with `%2F` between them:
 * `/v1/data/authz%2Fallow`. Then the lens [documentPath] reads it. A client that follows the OpenAPI description
 * encodes the `/` itself, and the filter does not change its URI.
 */
object DocumentPaths {
    /**
     * The filter of a module that joins the path of the document after each of the [routes], for example `/v1/data`,
     * for the default bundle and below `/bundles/{name}`. A request to another path does not change.
     */
    fun joined(vararg routes: String): Filter {
        val paths = Regex("((?:/bundles/[^/]+)?(?:${routes.joinToString("|") { Regex.escape(it) }})/)(.+)")
        return Filter { next -> { request -> next(joined(request, paths)) } }
    }

    private fun joined(request: Request, paths: Regex): Request {
        val match = paths.matchEntire(request.uri.path) ?: return request
        return request.uri(request.uri.path(match.groupValues[1] + match.groupValues[2].replace("/", "%2F")))
    }
}
