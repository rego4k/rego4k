package rego4k.demo.crawlers

import org.http4k.core.Method.GET
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.routing.RoutingHttpHandler
import org.http4k.routing.bind

/**
 * `GET /robots.txt`: the paths that a crawler must not visit. These are the pages with state in their URLs or their
 * signals (the debugger, tree shaking and the decisions), and the REST API. Each visit of a crawler there evaluates a
 * policy and gives a page that nobody needs in a search. The list of the policies and the page of each policy stay
 * open. The pages of the debugger, tree shaking and the decisions also have `<meta name="robots" content="noindex">`.
 */
object Robots {
    const val TEXT = """User-agent: *
Disallow: /debugger/
Disallow: /shaking/
Disallow: /policies/*/decisions
Disallow: /policies/*/signed-decisions
Disallow: /v1/
Disallow: /bundles/
Disallow: /openapi.json
"""

    val route: RoutingHttpHandler = "/robots.txt" bind GET to { Response(OK).header("Content-Type", "text/plain; charset=utf-8").body(TEXT) }
}
