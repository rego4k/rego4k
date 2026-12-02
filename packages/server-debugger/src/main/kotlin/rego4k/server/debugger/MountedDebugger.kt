package rego4k.server.debugger

import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.SEE_OTHER
import org.http4k.core.then
import org.http4k.filter.ServerFilters
import org.http4k.lens.Query
import rego4k.debugger.server.Debugger
import rego4k.debugger.signals.Signals
import rego4k.debugger.signals.SourceFile
import rego4k.decisions.bundles.BundleName
import rego4k.encodings.JsonWriter
import rego4k.server.DecisionServer

/**
 * This server with the policy debugger of `rego4k-debugger` below [path], for example `/debugger`. The debugger is
 * behind the authentication filter of the server, and it uses the `Rego` of the server, with its `RegoCache`. The
 * other requests go to the server.
 * - `GET /debugger/` is the page of the debugger with its example. `GET /debugger` redirects to it, because the page
 *   sends each action to a path relative to its own URL.
 * - `GET /debugger/?bundle=billing&query=data.billing.allow&input={"amount": 5}` is the page with the modules and the
 *   data of the bundle `billing`, the query and the input. Without a query, the query is `data`. If the server has no
 *   such bundle, the response is 404. If the name is not a `BundleName`, the response is 400.
 *
 * The debugger keeps no state, so this works with many instances of the server.
 */
fun DecisionServer.withDebugger(path: String = "/debugger"): HttpHandler {
    val debugger = Debugger(rego)
    val mounted = authentication.then(ServerFilters.CatchLensFailure()).then { request ->
        val inner = request.uri(request.uri.path(request.uri.path.removePrefix(path)))
        val name = bundleName(inner)
        when {
            inner.uri.path == "" -> Response(SEE_OTHER).header("Location", "$path/")
            inner.uri.path == "/" && inner.method == GET && name != null -> page(debugger, name, inner)
            else -> debugger(inner)
        }
    }
    return { request -> if (request.uri.path == path || request.uri.path.startsWith("$path/")) mounted(request) else this(request) }
}

/** The page of the debugger with the modules and the data of the bundle with the [name], and the query and the input of the [request]. */
private fun DecisionServer.page(debugger: Debugger, name: BundleName, request: Request): Response {
    val bundle = bundle(name) ?: return Response(NOT_FOUND).body("the server has no bundle $name")
    val modules = bundle.modules.map { (file, module) -> SourceFile(file.value, module.source) }
    // A data file of YAML is a data file of JSON in the debugger, at the same path.
    val dataFiles = bundle.dataFiles.flatMap { (name, files) ->
        files.map { SourceFile(name.value.substringBeforeLast('/', "").let { if (it.isEmpty()) "" else "$it/" } + SourceFile.DATA_FILE, JsonWriter.write(it.document(name, rego)).toString()) }
    }
    return debugger.page(Signals.of(modules + dataFiles, query(request) ?: "data", input(request).orEmpty()))
}

/** The name of the bundle of a page. */
private val bundleName = Query.map(::BundleName, BundleName::value).optional("bundle", "The name of a bundle of the server")

/** The query of a page, for example `data.billing.allow`. */
private val query = Query.optional("query", "The Rego query")

/** The input of a page, as JSON text. */
private val input = Query.optional("input", "The input document, as JSON text")
