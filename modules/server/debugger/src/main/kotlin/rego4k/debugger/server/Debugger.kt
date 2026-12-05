package rego4k.debugger.server

import org.http4k.contract.bindContract
import org.http4k.contract.RouteMetaDsl
import org.http4k.contract.contract
import org.http4k.contract.div
import org.http4k.contract.meta
import org.http4k.contract.openapi.ApiInfo
import org.http4k.contract.openapi.v3.OpenApi3
import org.http4k.contract.openapi.v3.OpenApi3ApiRenderer
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.http4k.core.with
import org.http4k.datastar.DatastarEvent.PatchElements
import org.http4k.datastar.DatastarEvent.PatchSignals
import org.http4k.datastar.Element
import org.http4k.datastar.Signal
import org.http4k.format.KondorJson
import org.http4k.routing.bind
import org.http4k.routing.routes
import rego4k.Rego
import rego4k.debugger.catalogs.BundleCatalog
import rego4k.debugger.components.DebuggerComponents
import rego4k.debugger.components.PageFrame
import rego4k.debugger.components.Part
import rego4k.debugger.colours.Colours
import rego4k.debugger.components.DefaultComponents
import rego4k.debugger.models.Action
import rego4k.debugger.pages.PageState
import rego4k.debugger.pages.Pages
import rego4k.debugger.pages.views
import rego4k.debugger.replays.Breakpoint
import rego4k.debugger.replays.Command
import rego4k.debugger.signals.EditorLimits
import rego4k.debugger.scripts.Script
import rego4k.debugger.signals.Signals
import rego4k.debugger.signals.writeSignals
import rego4k.debugger.tools.DebuggerTool
import rego4k.debugger.tools.opa.OPA_TOOLS

/**
 * The HTTP server of the debugger: the page, the Datastar client, and the actions of the page. The server keeps no
 * state. Each action gets all the signals of the page (see [Signals]), and its response patches the signals and the
 * page. Thus any instance of the server can answer any request, and the server can scale horizontally.
 *
 * - `GET /` is the page with the example (see [page]). `GET /datastar.js` is the Datastar client 1.0.5 with Rocket.
 * - `GET /?bundle=billing&query=data.billing.allow&input={...}` is the page with the files of the bundle `billing` of the
 *   [catalog]. Without a query, the query is the first example entrypoint of the bundle, or else the package of the
 *   first module. Without an input, the input is the first
 *   example input of the files. If the catalog has no such bundle, the response is 404.
 * - `POST /api/generated-vars`: show or hide the vars that the compiler made in the bindings.
 * - `POST /api/format`: format the JSON documents of the editors.
 * - `POST /api/steps/{step}`: show a step of the replay, for example the step of a line of the trace.
 * - `POST /api/bundles/{name}`: open a bundle of the catalog. `POST /api/examples/{index}`: copy an example input into
 *   the input. `POST /api/entrypoints/{index}`: make an entrypoint the query.
 * - The page sends each action, its scripts and its description to paths relative to its own. Thus a host application
 *   can serve the debugger below any path, for example `/admin/policies/debug/`, if it removes the path from each
 *   request (see `Mount` of `rego4k-server-core`).
 * - `POST /api/commands/{command}`: start a replay, or continue it (see [rego4k.debugger.replays.Command]).
 * - `POST /api/files/add`, `POST /api/files/rename` and `POST /api/files/delete`: add a file at the path of the signal
 *   `path`, give the focused file that path, or delete the focused file. The changes are in the signals until a save.
 *   The description of an example input moves and goes with it. `POST /api/files/describe`: open the description of
 *   the focused example input, and add an empty one if it has none.
 * - `POST /api/edit`, `POST /api/focus/{index}`, `POST /api/folders/{index}`, `POST /api/breakpoints/{row}` and
 *   `POST /api/breakpoints/remove/{index}`: the other actions of the page (see [Action]).
 * - `GET /rego-editor.js` and the other scripts: the web components of the page (see [Script]).
 * - `POST /api/save`: write the files that the user changed to the [catalog], if it is a `WritableCatalog`.
 * - `POST /api/texts/{field}`: the parse errors of the text of an editor, after a change of the text. The response
 *   patches only the errors, and not the signals, so that it cannot change the text of the editor.
 * - `POST /api/tools/{name}`: run a tool of the debugger, for example `api/tools/test` (see [DebuggerTool]).
 * - `GET /openapi.json`: the OpenAPI description of the actions.
 *
 * The [rego] compiles the modules at each action. Give it a `RegoCache`, so that it compiles the same modules only one
 * time. The [components] render the page (see [DebuggerComponents]). The [catalog] gives the bundles of the application
 * that the page can open, for example the bundles of a decision server. Without a catalog, the page shows no bundles.
 * The [frame] writes the document around the debugger, for example the navigation of a host application (see
 * [PageFrame]). If the signals of an action have more than the [limits], the action does nothing, and the page shows why
 * (see [EditorLimits]).
 * The [tools] run on the files, the query and the input, for example the tests (see [DebuggerTool]). By
 * default, they are the tools of OPA's command line ([OPA_TOOLS]). Give another list to leave out a tool or to add one.
 */
class Debugger @JvmOverloads constructor(
    rego: Rego,
    components: DebuggerComponents = DefaultComponents(),
    catalog: BundleCatalog? = null,
    frame: PageFrame = PageFrame.DEFAULT,
    private val limits: EditorLimits = EditorLimits.NONE,
    private val tools: List<DebuggerTool> = OPA_TOOLS,
) : HttpHandler {
    private val requests = Requests(rego, catalog)
    private val pages = Pages(components, Colours(rego), catalog, frame, tools)

    private val actions = contract {
        renderer = OpenApi3(
            ApiInfo("rego4k debugger", "1", "The actions of the page of the debugger, with Datastar signals and events"),
            KONDOR,
            // The schema of a body comes from the JSON of its example. The debugger has no Kondor converters.
            apiRenderer = OpenApi3ApiRenderer(KONDOR),
        )
        descriptionPath = "/openapi.json"
        routes += Action.COMMANDS / command meta {
            summary = "Start a replay, or continue it to the next step of the command"
            example()
        } bindContract POST to { command -> { request -> act(request) { requests.command(it, command) } } }
        routes += Action.EDIT meta {
            summary = "End the replay, and show the editors"
            example()
        } bindContract POST to { request -> act(request) { requests.edit(it) } }
        routes += Action.FOCUS / file meta {
            summary = "Focus a file, or the query"
            example()
        } bindContract POST to { index -> { request -> act(request) { requests.focus(it, index) } } }
        routes += Action.FOLDERS / folder meta {
            summary = "Open or close a folder of the explorer"
            example()
        } bindContract POST to { index -> { request -> act(request) { requests.folder(it, index) } } }
        routes += Action.ADD_FILE meta {
            summary = "Add a file at the path of the signal path, and focus it"
            example()
        } bindContract POST to { request -> act(request) { requests.addFile(it) } }
        routes += Action.RENAME_FILE meta {
            summary = "Give the file of the editors the path of the signal path"
            example()
        } bindContract POST to { request -> act(request) { requests.renameFile(it) } }
        routes += Action.DELETE_FILE meta {
            summary = "Delete the file of the editors"
            example()
        } bindContract POST to { request -> act(request) { requests.deleteFile(it) } }
        routes += Action.DESCRIBE meta {
            summary = "Open the description of the example input of the editors, and add an empty one if it has none"
            example()
        } bindContract POST to { request -> act(request) { requests.describe(it) } }
        routes += Action.SAVE meta {
            summary = "Write the files that the user changed to the catalog, if the catalog can write the bundle"
            example()
        } bindContract POST to { request -> act(request) { requests.save(it) } }
        routes += Action.TEXTS / text meta {
            summary = "Mark the parse errors of the text of an editor. The response patches only the errors"
            example()
        } bindContract POST to { field -> { request -> Response(OK).with(events of listOf(PatchElements(Element.of(pages.text(signals(request), field))))) } }
        routes += Action.GENERATED_VARS meta {
            summary = "Show the vars that the compiler made in the bindings, or hide them"
            example()
        } bindContract POST to { request -> act(request) { requests.generatedVars(it) } }
        routes += Action.FORMAT meta {
            summary = "Format the JSON documents of the editors and the files, if they parse"
            example()
        } bindContract POST to { request -> act(request) { requests.format(it) } }
        routes += Action.STEPS / step meta {
            summary = "Show a step of the replay, for example the step of a line of the trace"
            example()
        } bindContract POST to { step -> { request -> act(request) { requests.step(it, step) } } }
        routes += Action.TOOLS / tool meta {
            summary = "Run a tool of the debugger on the files, the query and the input, for example the tests"
            example()
        } bindContract POST to { name -> { request -> act(request) { requests.tool(it, tool(name)) } } }
        routes += Action.BUNDLES / bundle meta {
            summary = "Open a bundle of the catalog: its files, the package of its first module as the query, and its first example input"
            example()
        } bindContract POST to { name -> { request -> act(request) { requests.open(it, name) } } }
        routes += Action.ENTRYPOINTS / entrypoint meta {
            summary = "Make an entrypoint the query: an example entrypoint of the bundle, or the package of a module"
            example()
        } bindContract POST to { index -> { request -> act(request) { requests.entrypoint(it, index) } } }
        routes += Action.EXAMPLES / example meta {
            summary = "Copy an example input of the files into the input"
            example()
        } bindContract POST to { index -> { request -> act(request) { requests.example(it, index) } } }
        routes += Action.REMOVE_BREAKPOINT / breakpoint meta {
            summary = "Remove a breakpoint, by its index in the order of the files and the rows"
            example()
        } bindContract POST to { index -> { request -> act(request) { requests.removeBreakpoint(it, index) } } }
        routes += Action.BREAKPOINTS / row meta {
            summary = "Set or remove a breakpoint on a line of the source of the tab"
            example()
        } bindContract POST to { row -> { request -> act(request) { requests.breakpoint(it, row) } } }
    }

    private val routes = routes(
        "/" bind GET to { request ->
            when (val name = bundleName(request)) {
                null -> page(Signals.EXAMPLE)
                else -> requests.opened(name, query(request), input(request))?.let(::page)
                    ?: Response(NOT_FOUND).body("the catalog has no bundle $name")
            }
        },
        *Script.entries.map { it.route }.toTypedArray(),
        actions,
    )

    override fun invoke(request: Request) = routes(request)

    /** The tool with the [name]. If there is no such tool, the lens fails, and the response has the status 400. */
    private fun tool(name: String): DebuggerTool = tools.firstOrNull { it.name == name } ?: throw IllegalArgumentException("no tool $name")

    /**
     * The page with the [signals], for example from [Signals.of]. An application gives it at the path of the debugger,
     * to start the debugger with its own files, query and input.
     */
    fun page(signals: Signals): Response =
        Response(OK).header("Content-Type", "text/html; charset=utf-8").body(pages.document(PageState(signals, null, null)))

    /**
     * The page with a replay already started on [signals], paused at the first step in a policy (see [Command.START]).
     * An application uses this to open the debugger directly in a replay, for example on a failed test.
     */
    fun started(signals: Signals): Response =
        Response(OK).header("Content-Type", "text/html; charset=utf-8").body(pages.document(requests.command(signals, Command.START)))

    /**
     * The page with a replay already started on [signals], paused at the failing step in a policy file when the query
     * fails, or at the first step in a policy file when the query produces a value.
     */
    fun startedAtFailure(signals: Signals): Response =
        Response(OK).header("Content-Type", "text/html; charset=utf-8").body(pages.document(requests.startAtFailure(signals)))

    /** The response of the action [act] on the signals of the [request]. */
    private fun act(request: Request, act: (Signals) -> PageState): Response {
        val before = signals(request)
        val exceeded = limits.exceeded(before)
        return respond(if (exceeded == null) act(before) else PageState(before.saved(), exceeded, null), before)
    }

    /**
     * The response of an action: the signals and the HTML of the [state]. The [before] signals are the signals of the
     * request. If the page edits, or a replay starts or ends, the response replaces the element of the layout. In a
     * replay, it patches only the parts that can change: each small part, and each large part whose key in the signal
     * `views` changes (see [views]). Thus a step does not send the input and the data again.
     */
    private fun respond(state: PageState, before: Signals): Response {
        val views = views(state)
        val model = pages.model(state)
        val signals = state.signals.copy(views = views.map { (part, key) -> part.name.lowercase() to key }.toMap(), open = model.open)
        val html = if (before.editing || state.replayed == null) pages.element(model)
        else pages.parts(model, Part.entries.filter { part -> views[part] == null || before.views[part.name.lowercase()] != views[part] })
        return Response(OK).with(
            events of listOf(
                PatchSignals(Signal.of(writeSignals(signals))),
                // An event of server-sent events ends a line at a CR, so the HTML has no CR.
                PatchElements(Element.of(html.replace("\r", "&#13;"))),
            ),
        )
    }

    /**
     * The example of the body and of the response of each action, for the OpenAPI description. The example has a
     * breakpoint, a closed folder, a hash and a toggle, because the description cannot make the schema of an empty array
     * or object.
     */
    private fun RouteMetaDsl.example() {
        val example = Signals.EXAMPLE.copy(
            breakpoints = setOf(Breakpoint("policy.rego", 7)),
            closed = setOf(listOf("app")),
            hashes = Signals.EXAMPLE.files.take(1).associate { it.name to it.hash },
            open = mapOf("variables" to true),
        )
        receiving(signals to example)
        returning(OK, events to listOf(PatchSignals(Signal.of(writeSignals(example))), PatchElements(Element.of("""<div id="debugger">...</div>"""))))
    }
}

/** The JSON of the OpenAPI description. */
private val KONDOR = KondorJson()
