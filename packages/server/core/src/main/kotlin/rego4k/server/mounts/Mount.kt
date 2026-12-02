package rego4k.server.mounts

import org.http4k.core.HttpHandler
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.SEE_OTHER
import org.http4k.routing.RoutingHttpHandler
import org.http4k.routing.asRouter
import org.http4k.routing.bind

/**
 * The [handler] below the [prefix] of a host application, for example a `DecisionServer` or the debugger below
 * `/admin/policies`. The handler gets each request below the prefix without the prefix, so its routes start at `/`
 * and it does not know the prefix. A request to the prefix itself redirects to the prefix with a `/` at the end, with
 * the same query, because the page of the debugger sends its actions to paths relative to its own URL.
 *
 * [route] is the mount as a route of the `routes(...)` of the host. Give the full prefix of the request path, also in
 * nested `routes`. The host can put its own filters around it.
 */
class Mount(private val prefix: String, private val handler: HttpHandler) : HttpHandler {
    init {
        require(prefix.startsWith("/") && !prefix.endsWith("/")) { "a prefix starts with / and does not end with /: $prefix" }
    }

    /** True if the path of the [request] is the prefix or below it. */
    fun contains(request: Request): Boolean = request.uri.path == prefix || request.uri.path.startsWith("$prefix/")

    /** The response of the handler to the [request], which must be one that the mount [contains]. */
    override fun invoke(request: Request): Response =
        if (request.uri.path == prefix) Response(SEE_OTHER).header("Location", request.uri.path("$prefix/").toString())
        else handler(request.uri(request.uri.path(request.uri.path.removePrefix(prefix))))

    /** The mount as a route of a host. */
    val route: RoutingHttpHandler get() = ::contains.asRouter("below $prefix") bind this
}
