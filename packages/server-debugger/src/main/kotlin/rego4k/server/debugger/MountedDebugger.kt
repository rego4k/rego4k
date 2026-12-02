package rego4k.server.debugger

import org.http4k.core.HttpHandler
import org.http4k.core.Response
import org.http4k.core.Status.Companion.SEE_OTHER
import org.http4k.core.then
import rego4k.debugger.server.Debugger
import rego4k.server.DecisionServer

/**
 * This server with the policy debugger of `rego4k-debugger` below [path], for example `/debugger`. The debugger is
 * behind the authentication filter of the server, and it uses the `Rego` of the server, with its `RegoCache`. Its
 * catalog is the bundles of the server (see [ServerCatalog]). The other requests go to the server.
 * - `GET /debugger/` is the page of the debugger with its example and the catalog. `GET /debugger` redirects to it,
 *   because the page sends each action to a path relative to its own URL.
 * - `GET /debugger/?bundle=billing&query=data.billing.allow&input={"amount": 5}` is the page with the files of the
 *   bundle `billing`, the query and the input (see `Debugger`). If the server has no such bundle, the response is 404.
 *
 * The debugger keeps no state, so this works with many instances of the server.
 */
fun DecisionServer.withDebugger(path: String = "/debugger"): HttpHandler {
    val debugger = Debugger(rego, catalog = ServerCatalog(this))
    val mounted = authentication.then { request ->
        val inner = request.uri(request.uri.path(request.uri.path.removePrefix(path)))
        if (inner.uri.path == "") Response(SEE_OTHER).header("Location", "$path/") else debugger(inner)
    }
    return { request -> if (request.uri.path == path || request.uri.path.startsWith("$path/")) mounted(request) else this(request) }
}
