package rego4k.server.docs

import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Uri
import rego4k.encodings.JsonReader
import rego4k.server.ServerModule
import rego4k.server.docs.descriptions.Description
import rego4k.server.docs.pages.DocsFrame
import rego4k.server.styles.Tokens
import rego4k.server.docs.pages.docsPage

/**
 * The module `docs`: an HTML page at [path][module] that shows the OpenAPI descriptions of the server, with a link to
 * the JSON of each description. The page has no JavaScript, and it loads nothing from other hosts.
 *
 * The page reads each description from the modules after it in the list of the server, at each request. Thus put this
 * module before the modules that it describes, for example before the debugger for `/debugger/openapi.json`. The
 * description `/openapi.json` of the contract of the server is always after all the modules.
 */
object ApiDocs {
    /**
     * The module with the page at [path] of the [descriptions], in the [frame]. Each description is a path of the server,
     * for example `/openapi.json` or `/debugger/openapi.json`. The [tokens] give the colours, the fonts and the radius
     * of the page (see [Tokens]).
     */
    @JvmStatic
    @JvmOverloads
    fun module(
        descriptions: List<String> = listOf("/openapi.json"),
        path: String = "/openapi",
        frame: DocsFrame = DocsFrame.DEFAULT,
        tokens: Tokens = Tokens.DEFAULT,
    ): ServerModule =
        ServerModule("docs", emptyList(), Filter { next ->
            { request ->
                if (request.method != GET || request.uri.path != path) next(request)
                else Response(OK).header("Content-Type", "text/html; charset=utf-8")
                    .body(docsPage(path, descriptions.map { description(next, request.uri(Uri.of(it))) }, frame, tokens))
            }
        })

    /** The description that the [next] handler of the server gives for the [request]. */
    private fun description(next: HttpHandler, request: Request): Description {
        val response = next(request)
        check(response.status == OK) { "the server gave ${response.status} for the description ${request.uri.path}" }
        return Description.of(request.uri.path, JsonReader.parse(response.bodyString()))
    }
}
