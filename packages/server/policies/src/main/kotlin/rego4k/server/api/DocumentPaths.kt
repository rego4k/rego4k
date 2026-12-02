package rego4k.server.api

import org.http4k.core.Request

/**
 * The path of a document in a URI of the Data API, for example `authz/allow` in `/v1/data/authz/allow` and in
 * `/bundles/billing/v1/data/authz/allow`. A contract
 * route matches a fixed number of segments, but the path of a document has any number of parts. Thus [joined] joins the
 * parts into one segment, with `%2F` between them: `/v1/data/authz%2Fallow`. Then the lens [documentPath] reads it.
 * A client that follows the OpenAPI description encodes the `/` itself, and [joined] does not change its URI.
 */
internal object DocumentPaths {
    /**
     * The URIs of the Data API, for the default bundle or a named bundle, with and without a signature: the prefix,
     * then the path of the document.
     */
    private val DATA = Regex("((?:/bundles/[^/]+)?/v1(?:/signed)?/data/)(.+)")

    /**
     * The [request] with the path of its document in one segment of its URI. A request that is not to the Data API does
     * not change.
     */
    fun joined(request: Request): Request {
        val match = DATA.matchEntire(request.uri.path) ?: return request
        return request.uri(request.uri.path(match.groupValues[1] + match.groupValues[2].replace("/", "%2F")))
    }
}
