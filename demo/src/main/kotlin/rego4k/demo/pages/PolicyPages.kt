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
import org.http4k.core.Status.Companion.SEE_OTHER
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
import rego4k.demo.verifications.verification
import rego4k.debugger.catalogs.FileChange
import rego4k.debugger.catalogs.SaveException
import rego4k.debugger.colours.Colours
import rego4k.debugger.components.errors
import rego4k.debugger.models.Action
import rego4k.debugger.models.Field
import rego4k.debugger.signals.SourceFile
import rego4k.demo.bundles.DemoMetadata
import rego4k.demo.bundles.PureDecision
import rego4k.demo.bundles.PureDecisions
import rego4k.demo.catalogs.DemoCatalog
import rego4k.demo.directories.BundleDirectory
import rego4k.demo.directories.DemoDirectory
import rego4k.demo.directories.DirectoryException
import rego4k.demo.pages.decisions.DecisionKind
import rego4k.demo.pages.decisions.Decisions
import rego4k.demo.pages.decisions.ENVELOPE
import rego4k.demo.pages.decisions.NEW_EXAMPLE
import rego4k.demo.pages.decisions.PURE
import rego4k.demo.pages.decisions.SIGNED_INPUT
import rego4k.demo.pages.decisions.VALUES
import rego4k.demo.pages.decisions.decision
import rego4k.demo.pages.decisions.decisionPage
import rego4k.demo.pages.decisions.decisions
import rego4k.demo.verifications.DemoKeys
import rego4k.demo.verifications.Verification
import rego4k.signing.verifier.bundles.BundleName
import rego4k.encodings.JsonReader
import rego4k.encodings.JsonWriter
import rego4k.optins.Rego4kVolatile
import rego4k.server.bundles.HostedBundles
import rego4k.values.Bool
import rego4k.values.Obj
import rego4k.values.Str

/**
 * The pages of the policies of the bundles in the [directory]. They read the files of each bundle from the [catalog]
 * of the debugger, and ask the decision [server] for the decisions.
 * - `GET /`: the list of the policies.
 * - `POST /policies`: make a new bundle with the name in the signal `newBundle`. The response replaces the element
 *   `bundles`.
 * - `GET /policies/{name}`: the page of a policy, with its first example chosen.
 * - `POST /policies/{name}/examples/{example}`: choose an example. The response replaces the element `example`.
 * - `POST /policies/{name}/files/{path}`: show the file with the path in the code view. The response replaces the
 *   element `files`.
 * - `GET /debug`: a redirect to the debugger with the first bundle and its first example. The navigation opens it.
 * - `POST /policies/{name}/api/texts/input`: the errors of the input, after a change of its text (see `textEditor`).
 *   The editor sends this action to a path relative to the page of the decisions.
 *
 * Each [DecisionKind] has its own page of the decisions. The paths of the unsigned decisions are these. The paths of the
 * signed decisions have `signed-decisions` in place of `decisions`:
 * - `GET /decisions?bundle={name}&example={example}`: a redirect to the page of the decisions of the bundle, or of the
 *   first bundle if there is no parameter `bundle`. The choice of the bundle on the page of the decisions sends it.
 * - `GET /policies/{name}/decisions?example={example}`: the page of the decisions, with the input of the example, or
 *   of the first example if there is no parameter `example`.
 * - `POST /policies/{name}/decisions`: ask the decision server for the decision of the input in the signals. The
 *   response replaces the element `decision`. If the input is not JSON, the page does not call the server (see [decide]).
 * - `POST /policies/{name}/decisions/examples`: save the input in the signals as a new example with the name in the
 *   signal `newExample`. The response replaces the element `decisions`.
 * - `POST /policies/{name}/decisions/examples/{example}`: copy the example into the signal `input`. The response
 *   patches the signal and replaces the element `decisions`.
 *
 * Only the signed decisions have this path:
 * - `POST /policies/{name}/signed-decisions/verify`: verify the envelope in the signal `envelope` (see [Verification]),
 *   and compare its digests with the input in the signals. The response replaces the element `verification`.
 */
@OptIn(Rego4kVolatile::class)
class PolicyPages(
    private val directory: DemoDirectory,
    private val catalog: DemoCatalog,
    private val bundles: HostedBundles,
    server: HttpHandler,
    private val signedInput: Boolean = false,
    private val pure: PureDecisions = PureDecisions(),
) {
    private val calls = Decisions(server)
    private val colours = Colours(bundles.rego)

    /** The routes of the pages. A request that a lens cannot read gets the status 400. */
    val routes: RoutingHttpHandler = ServerFilters.CatchLensFailure().then(routes(
        "/" bind GET to { policies().let { (policies, errors) -> html(policyList(policies, errors, directory.writable)) } },
        "/policies" bind POST to { request ->
            val name = signal(request, NEW_BUNDLE)
            val status = try {
                catalog.create(name)?.let { "Made the bundle $name, but the decision server cannot host it: $it" } ?: "Made the bundle $name."
            } catch (e: DirectoryException) {
                e.message
            }
            val (policies, errors) = policies()
            patch(signals = """{"$NEW_BUNDLE": ""}""") { bundles(policies, errors, directory.writable, status) }
        },
        "/policies/{name}" bind GET to { request ->
            val policy = policy(request.path("name")!!)
            if (policy == null) notFound else html(policyPage(policy, policy.examples.firstOrNull()))
        },
        "/policies/{name}/examples/{example}" bind POST to { request -> patch(request) { policy, example -> example(policy, example) } },
        "/policies/{name}/files/{path:.*}" bind POST to { request ->
            val policy = policy(request.path("name")!!)
            val file = policy?.file(request.path("path")!!)
            if (policy == null || file == null) notFound else patch { files(policy, file) }
        },
        DEBUG bind GET to {
            val policy = policies().first.firstOrNull()
            redirect(policy?.examples?.firstOrNull()?.let(policy::debuggerUrl) ?: DEBUGGER)
        },
        "/policies/{name}${DecisionKind.SIGNED.path}/verify" bind POST to { request ->
            val policy = policy(request.path("name")!!)
            val envelope = signal(request, ENVELOPE)
            val input = input(signal(request, Field.INPUT.signal))
            val value = if (input.errors.isEmpty() && input.text.isNotBlank()) JsonReader.parse(input.text) else null
            when {
                policy == null -> notFound
                value == null -> patch { verification(Action(policy.verifyPath), null, "The input on this page is not JSON, so the page cannot compare its digest.") }
                else -> patch {
                    verification(Action(policy.verifyPath), Verification.of(envelope, value, bundles.policy(BundleName(policy.name)), DemoKeys.verifier, DemoKeys.trust))
                }
            }
        },
        "/policies/{name}/${Action.text(Field.INPUT).path}" bind POST to { request -> patch { errors(COMPONENTS, input(signal(request, Field.INPUT.signal))) } },
        routes(DecisionKind.entries.map(::decisionRoutes)),
    ))

    /** The routes of the page of the decisions of the [kind]. */
    private fun decisionRoutes(kind: DecisionKind): RoutingHttpHandler = routes(
        kind.path bind GET to { request ->
            val name = request.query("bundle") ?: directory.bundles().firstOrNull()?.name
            val policy = name?.let(::policy)
            when {
                name == null -> redirect("/")
                policy == null -> notFound
                else -> redirect(policy.decisionsUrl(kind, request.query("example")?.let(policy::example)))
            }
        },
        "/policies/{name}${kind.path}" bind GET to { request ->
            val policy = policy(request.path("name")!!)
            val example = request.query("example")?.let { policy?.example(it) } ?: policy?.examples?.firstOrNull()
            if (policy == null) notFound else html(decisionPage(kind, policy, names(), example, input(example?.text ?: "{}"), signedInput))
        },
        "/policies/{name}${kind.path}" bind POST to { request -> decide(kind, request) },
        "/policies/{name}${kind.path}/examples" bind POST to { request ->
            val name = request.path("name")!!
            val input = input(signal(request, Field.INPUT.signal))
            val example = signal(request, NEW_EXAMPLE)
            val status = when {
                !EXAMPLE_NAME.matches(example) -> "The name '$example' is not 1 to 64 lower-case letters, digits and '-', with a letter or a digit first."
                input.errors.isNotEmpty() -> input.errors.first()
                else -> try {
                    catalog.save(name, listOf(FileChange.Write(SourceFile("${SourceFile.EXAMPLES}/$example${SourceFile.EXAMPLE_SUFFIX}", input.text), null)))
                } catch (e: SaveException) {
                    e.message
                }
            }
            val policy = policy(name)
            if (policy == null) notFound else patch { decisions(kind, policy, names(), policy.example(example), input, status, signedInput) }
        },
        "/policies/{name}${kind.path}/examples/{example}" bind POST to { request ->
            val policy = policy(request.path("name")!!)
            val example = policy?.example(request.path("example")!!)
            if (policy == null || example == null) notFound
            else patch(inputSignal(example.text)) { decisions(kind, policy, names(), example, input(example.text), null, signedInput) }
        },
    )

    /**
     * The decision of the [kind] for the input in the signals of the [request], as an event that replaces the element
     * `decision`. If the input is not JSON, the page does not call the server.
     * - An unsigned decision: if the signal `pure` is true, the page also evaluates the decision with only the pure and the
     *   provided builtins (see [PureDecisions]).
     * - A signed decision: the signal `values` chooses its values, "" for the hashes only or `input,policy`. The response
     *   also patches the signal `envelope` with the DSSE envelope, or "" if the server did not sign the decision.
     */
    private fun decide(kind: DecisionKind, request: Request): Response {
        val policy = policy(request.path("name")!!) ?: return notFound
        val input = input(signal(request, Field.INPUT.signal))
        val valid = input.errors.isEmpty()
        return when (kind) {
            DecisionKind.UNSIGNED -> {
                val call = if (valid) calls.unsigned(policy, input.text) else null
                val pure = if (valid && flag(request, PURE)) pureDecision(policy, input.text) else null
                patch { decision(policy, input, call, pure) }
            }
            DecisionKind.SIGNED -> {
                val upstream = if (signedInput) optionalSignal(request, SIGNED_INPUT) else ""
                val call = if (valid) calls.signed(policy, input.text, upstream, optionalSignal(request, VALUES)) else null
                val envelope = call?.response?.takeIf { it.status == OK }?.bodyString().orEmpty()
                patch(envelopeSignal(envelope)) { decision(policy, input, call, null) }
            }
        }
    }

    /**
     * The decision of the [policy] for the JSON [input] with only the pure and the provided builtins (see [PureDecisions]).
     * The engine reads the bundle from the directory.
     */
    private fun pureDecision(policy: DemoPolicy, input: String): PureDecision = try {
        val bundle = directory.bundle(policy.name)?.bundle() ?: return PureDecision.Refused("The demo has no bundle ${policy.name}.")
        pure.of(bundle, policy.metadata.query, if (input.isBlank()) null else JsonReader.parse(input))
    } catch (e: DirectoryException) {
        PureDecision.Refused(e.message ?: "The demo cannot read the bundle ${policy.name}.")
    }

    /** The JSON [text] of the input, coloured, with the error if it is not JSON. */
    private fun input(text: String) = colours.json(Field.INPUT, "the input", text, readOnly = false)

    /** The names of the bundles of the directory, in their order. */
    private fun names(): List<String> = directory.bundles().map { it.name }

    /** The policies of the bundles of the directory, and the errors of the bundles that the demo cannot read. */
    private fun policies(): Pair<List<DemoPolicy>, List<String>> {
        val read = directory.bundles().map { bundle ->
            try {
                Result.success(policy(bundle))
            } catch (e: DirectoryException) {
                Result.failure(e)
            }
        }
        return read.mapNotNull { it.getOrNull() } to read.mapNotNull { it.exceptionOrNull()?.message }
    }

    /** The policy of the bundle with the [name], or null if there is no such bundle. */
    private fun policy(name: String): DemoPolicy? = directory.bundle(name)?.let(::policy)

    /** The policy of the bundle in the [directory], with the files on the disk now. */
    private fun policy(directory: BundleDirectory): DemoPolicy {
        val bundle = directory.bundle()
        val files = catalog.files(directory, bundle)
        return DemoPolicy(directory.name, bundle.manifest?.revision, DemoMetadata.of(directory, bundle), files, catalog.readOnly(directory.name) == null)
    }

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
     * writes. If there are [signals], an event before it patches the signals with that JSON.
     */
    private fun patch(signals: String? = null, element: FlowContent.() -> Unit): Response {
        val html = createHTML(prettyPrint = false).div { element() }.removePrefix("<div>").removeSuffix("</div>")
        val patches = listOfNotNull(signals?.let { PatchSignals(Signal.of(it)) })
        // An event of server-sent events ends a line at a CR, so the HTML has no CR.
        return Response(OK).with(events of patches + PatchElements(Element.of(html.replace("\r", "&#13;"))))
    }
}

/** A redirect to the [location], as a response to a form or a link: the browser gets the location. */
private fun redirect(location: String) = Response(SEE_OTHER).header("Location", location)

private fun html(page: String) = Response(OK).header("Content-Type", "text/html; charset=utf-8").body(page)

private val notFound = Response(NOT_FOUND)

/** The body of the response to a Datastar action: the events that patch the page. */
private val events = Body.datastarEvents().toLens()

/**
 * The text of the signal [name] in the body of the Datastar action [request]. If the body has no such signal, the lens
 * fails, and the response has the status 400.
 */
private fun signal(request: Request, name: String): String = Body.string(ContentType.APPLICATION_JSON, "The Datastar signals of the page").map { json ->
    ((JsonReader.parse(json) as? Obj)?.get(name) as? Str)?.value ?: throw IllegalArgumentException("the signals have no $name")
}.toLens()(request)

/** The text of the signal [name] in the body of the Datastar action [request], or "" if the body has no such text. */
private fun optionalSignal(request: Request, name: String): String = Body.string(ContentType.APPLICATION_JSON, "The Datastar signals of the page").map { json ->
    ((JsonReader.parse(json) as? Obj)?.get(name) as? Str)?.value.orEmpty()
}.toLens()(request)

/**
 * The boolean signal [name] in the body of the Datastar action [request], or false if the body has no such boolean. A
 * body that is not JSON makes the lens fail, and the response has the status 400.
 */
private fun flag(request: Request, name: String): Boolean = Body.string(ContentType.APPLICATION_JSON, "The Datastar signals of the page").map { json ->
    ((JsonReader.parse(json) as? Obj)?.get(name) as? Bool)?.value ?: false
}.toLens()(request)

/** The name of a new example: it is the name of a file and a part of a URL. */
private val EXAMPLE_NAME = Regex("[a-z0-9][a-z0-9-]{0,63}")

/** The JSON of the signal with the input [text], as a patch of the signals gives it. */
private fun inputSignal(text: String): String = JsonWriter.write(Obj.of(Field.INPUT.signal to Str(text)), escapeHtml = false).toString()

/** The JSON of the signal with the [envelope] of the signed decision, as a patch of the signals gives it. */
private fun envelopeSignal(envelope: String): String = JsonWriter.write(Obj.of(ENVELOPE to Str(envelope)), escapeHtml = false).toString()
