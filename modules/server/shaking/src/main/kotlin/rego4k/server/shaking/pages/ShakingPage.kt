package rego4k.server.shaking.pages

import kotlinx.html.FlowContent
import kotlinx.html.div
import kotlinx.html.html
import kotlinx.html.script
import kotlinx.html.stream.createHTML
import kotlinx.html.style
import kotlinx.html.unsafe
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
import org.http4k.datastar.DatastarEvent.PatchElements
import org.http4k.datastar.DatastarEvent.PatchSignals
import org.http4k.datastar.Element
import org.http4k.datastar.Signal
import org.http4k.filter.ServerFilters
import org.http4k.lens.datastarEvents
import org.http4k.lens.string
import org.http4k.routing.bind
import org.http4k.routing.path
import org.http4k.routing.routes
import rego4k.debugger.components.DebuggerComponents
import rego4k.debugger.components.DefaultComponents
import rego4k.debugger.components.PageElements
import rego4k.debugger.components.PageFrame
import rego4k.debugger.components.sourceStyles
import rego4k.debugger.scripts.Script
import rego4k.debugger.scripts.requestFailure
import rego4k.server.bundles.HostedBundles
import rego4k.server.styles.Tokens
import rego4k.signing.verifier.bundles.BundleName

/**
 * The tree shaking page of the [bundles]: choose a bundle and its entrypoints, and see what tree shaking does to each
 * file (see `Bundle.shakeDryRun`), and which entrypoints keep each rule (see `Bundle.keptRules`). The explorer and the
 * code view are the [components] of the debugger. The [frame] writes the document around the page, for example the
 * navigation of a host application. The server keeps no state: all the state of the page is in its signals (see
 * [PageState]). The page opens on the [firstBundle], by default the default bundle of the server, and shakes it for the
 * [firstEntrypoints].
 *
 * - `GET /?bundle=billing&entrypoint=billing/allow` is the page with the dry run of the bundle `billing` for the
 *   entrypoint. Give `entrypoint` one time for each entrypoint. `file` is the index of the file in the code view, and
 *   `view` is `dry-run` (the default) or `shaken`. Without a bundle, the page shows the [firstBundle], and without an
 *   entrypoint, the [firstEntrypoints]. If these are empty, or if the URL has a bundle but no entrypoint, the page shows
 *   the dry run of the default entrypoint (see `ShakingModel.defaultEntrypoint`). If the server has no such bundle, the
 *   response is 404.
 * - `GET /datastar.js` is the Datastar client, and the other scripts of `Script` are the web components.
 * - `POST /api/shake`: the dry run of the bundle and the entrypoints of the signals, with the first file. The entrypoints
 *   in the field are added first.
 * - `POST /api/bundle`: show the bundle of the signals, with its default entrypoint.
 * - `POST /api/entrypoints/add`: add the entrypoints in the field to the entrypoints. This does not shake the bundle.
 * - `POST /api/entrypoints/remove/{index}`: remove the entrypoint with the index. This does not shake the bundle.
 * - `POST /api/files/{index}`: show the file with the index.
 * - `POST /api/views/{view}`: show the file in the view `dry-run` or `shaken`.
 *
 * The page sends each action and its script to paths relative to its own, so its URL must end with `/`.
 */
class ShakingPage @JvmOverloads constructor(
    private val bundles: HostedBundles,
    private val frame: PageFrame = PageFrame.DEFAULT,
    private val tokens: Tokens = Tokens.DEFAULT,
    private val components: DebuggerComponents = DefaultComponents(),
    private val firstBundle: BundleName = HostedBundles.DEFAULT,
    private val firstEntrypoints: List<String> = emptyList(),
) : HttpHandler {
    private val routes = ServerFilters.CatchLensFailure().then(
        routes(
            "/" bind GET to { request ->
                val bundle = request.query(PageState.BUNDLE)
                val entrypoints = request.queries(PageState.ENTRYPOINT).filterNotNull().flatMap(PageState::entrypointsIn).distinct()
                val state = PageState(
                    bundle ?: firstBundle.value,
                    entrypoints.ifEmpty { if (bundle == null) firstEntrypoints else emptyList() },
                    "",
                    request.query(PageState.FILE)?.toIntOrNull() ?: 0,
                    request.query(PageState.VIEW)?.let(View::of) ?: View.DRY_RUN,
                )
                ShakingModel.of(state, bundles)?.let { Response(OK).header("Content-Type", "text/html; charset=utf-8").body(document(it)) }
                    ?: notFound(state)
            },
            *Script.entries.map { it.route }.toTypedArray(),
            "/$SHAKE" bind POST to { request -> act(signals(request).added().copy(file = 0), Changed.DRY_RUN) },
            "/$BUNDLE" bind POST to { request -> act(signals(request).copy(entrypoints = emptyList(), entrypoint = "", file = 0), Changed.DRY_RUN) },
            "/$ADD" bind POST to { request -> edit(signals(request).added()) },
            "/$REMOVE/{index}" bind POST to { request ->
                val index = request.path("index")?.toIntOrNull()
                if (index == null) Response(NOT_FOUND) else edit(signals(request).removed(index))
            },
            "/$FILES/{index}" bind POST to { request ->
                val index = request.path("index")?.toIntOrNull()
                if (index == null) Response(NOT_FOUND) else act(signals(request).copy(file = index), Changed.FILE)
            },
            "/$VIEWS/{view}" bind POST to { request ->
                val view = request.path("view")?.let(View::of)
                if (view == null) Response(NOT_FOUND) else act(signals(request).copy(view = view), Changed.FILE)
            },
        ),
    )

    override fun invoke(request: Request): Response = routes(request)

    /** The whole page of the [model], in the frame. */
    private fun document(model: ShakingModel): String = "<!doctype html>\n" + createHTML(prettyPrint = false).html {
        val elements = PageElements(
            title = "Tree shaking",
            head = {
                for (script in Script.entries) script(type = "module", src = script.fileName) {}
                sourceStyles(tokens)
                style { unsafe { +STYLES } }
            },
            content = {
                div(classes = SIGNALS) {
                    attributes["data-signals"] = model.state.json()
                    shaking(components, model, changed = null)
                    requestFailure()
                }
            },
        )
        frame.page(this, elements)
    }

    /**
     * The response of an action that changes the part [changed], in the [state]: an event that patches the signals, and an
     * event that replaces the element `shaking`.
     */
    private fun act(state: PageState, changed: Changed): Response {
        val model = ShakingModel.of(state, bundles) ?: return notFound(state)
        return patch(model.state) { shaking(components, model, changed) }
    }

    /**
     * The response of an action that changes the entrypoints in the [state], but does not shake the bundle: an event that
     * patches the signals, and an event that replaces the field of the entrypoints.
     */
    private fun edit(state: PageState): Response = patch(state) { entrypointField(state) }

    /** An event that patches the signals of the [state], and an event that replaces the element that [element] writes. */
    private fun patch(state: PageState, element: FlowContent.() -> Unit): Response {
        val html = createHTML(prettyPrint = false).div { element() }.removePrefix("<div>").removeSuffix("</div>")
        // An event of server-sent events ends a line at a CR, so the HTML has no CR.
        return Response(OK).with(events of listOf(PatchSignals(Signal.of(state.json())), PatchElements(Element.of(html.replace("\r", "&#13;")))))
    }

    private fun notFound(state: PageState) = Response(NOT_FOUND).body("the server has no bundle ${state.bundle}")

    companion object {
        /** The paths of the actions, relative to the page. */
        const val SHAKE = "api/shake"
        const val BUNDLE = "api/bundle"
        const val ADD = "api/entrypoints/add"
        const val REMOVE = "api/entrypoints/remove"
        const val FILES = "api/files"
        const val VIEWS = "api/views"

        /** The class of the element that holds the signals of the page and the element `shaking`. Its style fills its box. */
        const val SIGNALS = "shaking-signals"
    }
}

/** The body of the response to a Datastar action: the events that patch the page. */
private val events = Body.datastarEvents().toLens()

/** The signals in the body of a Datastar action. If they are not the signals of the page, the response is 400. */
private val signals = Body.string(ContentType.APPLICATION_JSON, "The Datastar signals of the tree shaking page").map(PageState::of).toLens()
