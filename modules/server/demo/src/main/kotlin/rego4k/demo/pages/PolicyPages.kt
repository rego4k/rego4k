package rego4k.demo.pages

import kotlinx.html.FlowContent
import kotlinx.html.div
import kotlinx.html.stream.createHTML
import org.http4k.core.Body
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.http4k.core.with
import org.http4k.datastar.DatastarEvent.PatchElements
import org.http4k.datastar.Element
import org.http4k.lens.datastarEvents
import org.http4k.routing.RoutingHttpHandler
import org.http4k.routing.bind
import org.http4k.routing.path
import org.http4k.routing.routes
import rego4k.debugger.signals.SourceFile
import rego4k.demo.bundles.DemoMetadata
import rego4k.server.bundles.HostedBundles
import rego4k.server.bundles.HostedPolicy
import rego4k.server.debugger.ServerCatalog

/**
 * The pages of the policies of the [bundles]. They show the files of each bundle from the catalog of the debugger
 * ([ServerCatalog]), and ask the decision [server] for the decisions.
 * - `GET /`: the list of the policies.
 * - `GET /policies/{name}`: the page of a policy, with its first example chosen.
 * - `POST /policies/{name}/examples/{example}`: choose an example. The response replaces the element `example`.
 * - `POST /policies/{name}/examples/{example}/decision`: ask the decision server for the decision of the example. The
 *   response replaces the element `example`, with the decision and the signed decision.
 * - `POST /policies/{name}/files/{path}`: show the file with the path in the code view. The response replaces the
 *   element `files`.
 */
class PolicyPages(private val bundles: HostedBundles, server: HttpHandler) {
    private val catalog = ServerCatalog(bundles)
    private val decisions = Decisions(server)

    /** The routes of the pages. */
    val routes: RoutingHttpHandler = routes(
        "/" bind GET to { html(policyList(bundles.policies.map(::policy))) },
        "/policies/{name}" bind GET to { request ->
            val policy = policy(request.path("name")!!)
            if (policy == null) notFound else html(policyPage(policy, policy.examples.first()))
        },
        "/policies/{name}/examples/{example}" bind POST to { request -> patch(request) { policy, example -> example(policy, example, emptyList()) } },
        "/policies/{name}/examples/{example}/decision" bind POST to { request ->
            patch(request) { policy, example -> example(policy, example, decisions.of(policy, example)) }
        },
        "/policies/{name}/files/{path:.*}" bind POST to { request ->
            val policy = policy(request.path("name")!!)
            val file = policy?.file(request.path("path")!!)
            if (policy == null || file == null) notFound else patch { files(policy, file) }
        },
    )

    /** The policy of the bundle with the [name], or null if there is no such bundle. */
    private fun policy(name: String): DemoPolicy? = bundles.policies.firstOrNull { it.name.value == name }?.let(::policy)

    /** The policy of the [hosted] bundle. */
    private fun policy(hosted: HostedPolicy) =
        DemoPolicy(hosted.name.value, hosted.revision, DemoMetadata.of(hosted), catalog.files(hosted.name.value)!!)

    /**
     * The response to a Datastar action on the example in the path of the [request]: an event that replaces the element
     * `example` with the HTML that [element] writes.
     */
    private fun patch(request: Request, element: FlowContent.(DemoPolicy, SourceFile) -> Unit): Response {
        val policy = policy(request.path("name")!!) ?: return notFound
        val example = policy.example(request.path("example")!!) ?: return notFound
        return patch { element(policy, example) }
    }

    /** The response to a Datastar action: an event that replaces the element with the id of the HTML that [element] writes. */
    private fun patch(element: FlowContent.() -> Unit): Response {
        val html = createHTML(prettyPrint = false).div { element() }.removePrefix("<div>").removeSuffix("</div>")
        // An event of server-sent events ends a line at a CR, so the HTML has no CR.
        return Response(OK).with(events of listOf(PatchElements(Element.of(html.replace("\r", "&#13;")))))
    }
}

private fun html(page: String) = Response(OK).header("Content-Type", "text/html; charset=utf-8").body(page)

private val notFound = Response(NOT_FOUND)

/** The body of the response to a Datastar action: the events that patch the page. */
private val events = Body.datastarEvents().toLens()
