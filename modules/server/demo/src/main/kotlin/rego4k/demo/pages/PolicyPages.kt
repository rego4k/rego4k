package rego4k.demo.pages

import kotlinx.html.FlowContent
import kotlinx.html.div
import kotlinx.html.stream.createHTML
import org.http4k.core.Body
import org.http4k.core.ContentType
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.http4k.core.then
import org.http4k.core.with
import org.http4k.filter.ServerFilters
import org.http4k.datastar.DatastarEvent.PatchElements
import org.http4k.datastar.DatastarEvent.PatchSignals
import org.http4k.datastar.Element
import org.http4k.datastar.Signal
import org.http4k.lens.datastarEvents
import org.http4k.lens.string
import org.http4k.routing.RoutingHttpHandler
import org.http4k.routing.bind
import org.http4k.routing.path
import org.http4k.routing.routes
import rego4k.debugger.colours.Colours
import rego4k.debugger.components.errors
import rego4k.debugger.models.Action
import rego4k.debugger.models.Field
import rego4k.debugger.signals.SourceFile
import rego4k.demo.bundles.DemoMetadata
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.optins.Rego4kVolatile
import rego4k.server.bundles.HostedBundles
import rego4k.server.bundles.HostedPolicy
import rego4k.server.debugger.ServerCatalog
import rego4k.values.Obj
import rego4k.values.Str

/**
 * The pages of the policies of the [bundles]. They show the files of each bundle from the catalog of the debugger
 * ([ServerCatalog]), and ask the decision [server] for the decisions.
 * - `GET /`: the list of the policies.
 * - `GET /policies/{name}`: the page of a policy, with its first example chosen.
 * - `POST /policies/{name}/examples/{example}`: choose an example. The response replaces the element `example`.
 * - `POST /policies/{name}/files/{path}`: show the file with the path in the code view. The response replaces the
 *   element `files`.
 * - `GET /policies/{name}/decisions?example={example}`: the page of the decisions, with the input of the example, or
 *   of the first example if there is no parameter `example`.
 * - `POST /policies/{name}/decisions`: ask the decision server for the decision of the input in the signals. The
 *   response replaces the element `decision`. If the input is not JSON, the page does not call the server.
 * - `POST /policies/{name}/decisions/examples/{example}`: copy the example into the signal `input`. The response
 *   patches the signal and replaces the element `decisions`.
 * - `POST /policies/{name}/api/texts/input`: the errors of the input, after a change of its text (see `textEditor`).
 *   The editor sends this action to a path relative to the page of the decisions.
 */
@OptIn(Rego4kVolatile::class)
class PolicyPages(private val bundles: HostedBundles, server: HttpHandler) {
    private val catalog = ServerCatalog(bundles)
    private val calls = Decisions(server)
    private val colours = Colours(bundles.rego)

    /** The routes of the pages. A request that a lens cannot read gets the status 400. */
    val routes: RoutingHttpHandler = ServerFilters.CatchLensFailure().then(routes(
        "/" bind GET to { html(policyList(bundles.policies.map(::policy))) },
        "/policies/{name}" bind GET to { request ->
            val policy = policy(request.path("name")!!)
            if (policy == null) notFound else html(policyPage(policy, policy.examples.first()))
        },
        "/policies/{name}/examples/{example}" bind POST to { request -> patch(request) { policy, example -> example(policy, example) } },
        "/policies/{name}/files/{path:.*}" bind POST to { request ->
            val policy = policy(request.path("name")!!)
            val file = policy?.file(request.path("path")!!)
            if (policy == null || file == null) notFound else patch { files(policy, file) }
        },
        "/policies/{name}/decisions" bind GET to { request ->
            val policy = policy(request.path("name")!!)
            val example = request.query("example")?.let { policy?.example(it) } ?: policy?.examples?.first()
            if (policy == null || example == null) notFound else html(decisionPage(policy, input(example.text)))
        },
        "/policies/{name}/decisions" bind POST to { request ->
            val policy = policy(request.path("name")!!)
            val input = input(signalInput(request))
            when {
                policy == null -> notFound
                input.errors.isNotEmpty() -> patch { decision(input, emptyList()) }
                else -> patch { decision(input, calls.of(policy, input.text)) }
            }
        },
        "/policies/{name}/decisions/examples/{example}" bind POST to { request ->
            val policy = policy(request.path("name")!!)
            val example = policy?.example(request.path("example")!!)
            if (policy == null || example == null) notFound
            else patch(example.text) { decisions(policy, input(example.text), emptyList()) }
        },
        "/policies/{name}/${Action.text(Field.INPUT).path}" bind POST to { request -> patch { errors(COMPONENTS, input(signalInput(request))) } },
    ))

    /** The JSON [text] of the input, coloured, with the error if it is not JSON. */
    private fun input(text: String) = colours.json(Field.INPUT, "the input", text, readOnly = false)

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

    /**
     * The response to a Datastar action: an event that replaces the element with the id of the HTML that [element]
     * writes. If there is an [input], an event before it sets the signal `input` to that text.
     */
    private fun patch(input: String? = null, element: FlowContent.() -> Unit): Response {
        val html = createHTML(prettyPrint = false).div { element() }.removePrefix("<div>").removeSuffix("</div>")
        val signals = listOfNotNull(input?.let { PatchSignals(Signal.of(inputSignal(it))) })
        // An event of server-sent events ends a line at a CR, so the HTML has no CR.
        return Response(OK).with(events of signals + PatchElements(Element.of(html.replace("\r", "&#13;"))))
    }
}

private fun html(page: String) = Response(OK).header("Content-Type", "text/html; charset=utf-8").body(page)

private val notFound = Response(NOT_FOUND)

/** The body of the response to a Datastar action: the events that patch the page. */
private val events = Body.datastarEvents().toLens()

/** The signal `input` of the page of the decisions in the body of a Datastar action: the JSON text of the input. */
private val signalInput = Body.string(ContentType.APPLICATION_JSON, "The Datastar signals of the page of the decisions").map { json ->
    ((JsonReader.parse(json) as? Obj)?.get(Field.INPUT.signal) as? Str)?.value ?: throw IllegalArgumentException("the signals have no input")
}.toLens()

/** The JSON of the signals with the input [text], as `data-signals` and a patch of the signals give them. */
internal fun inputSignal(text: String): String = JsonWriter.write(Obj.of(Field.INPUT.signal to Str(text)), escapeHtml = false).toString()
