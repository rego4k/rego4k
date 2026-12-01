package rego4k.debugger.server

import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Method.PUT
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.CONFLICT
import org.http4k.core.Status.Companion.NO_CONTENT
import org.http4k.core.Status.Companion.OK
import org.http4k.routing.bind
import org.http4k.routing.routes
import rego4k.Rego
import rego4k.debugger.pages.Pages
import rego4k.debugger.sessions.Command
import rego4k.debugger.sessions.Session
import rego4k.encodings.JsonWriter
import rego4k.errors.RegoException
import rego4k.values.Null
import rego4k.values.Obj
import rego4k.values.Str

/**
 * The HTTP server of the debugger: the page (see [Pages]) and the API. The API holds one [Session] at a time. Each
 * request and each response has a JSON body.
 *
 * - `POST /api/sessions` compiles the modules, and starts a session of the query (see [StartRequest]). The response is
 *   the snapshot at the first step (see [snapshotJson]), with the `input` and the `data` documents.
 *   A new session stops the session before it.
 * - `POST /api/commands` with `{"command": "step_over"}` sends a [Command] to the session. The response is the snapshot
 *   at the next pause or at the end. The commands are `step_into`, `step_over`, `step_out`, `continue` and `stop`.
 * - `PUT /api/breakpoints` with `[{"file": "policy.rego", "row": 7}]` sets the breakpoints of the session.
 *
 * A request that is not correct, for example a module with a parse error, gets the status 400 and `{"error": "..."}`.
 */
class Debugger(private val rego: Rego, private val pages: Pages) : HttpHandler {
    private var session: Session? = null

    private val routes = routes(
        "/" bind GET to { pages.response("index.html") },
        "/debugger.js" bind GET to { pages.response("debugger.js") },
        "/debugger.css" bind GET to { pages.response("debugger.css") },
        "/api/sessions" bind POST to { request -> answer { start(StartRequest.read(request.bodyString())) } },
        "/api/commands" bind POST to { request -> answer { command(readCommand(request.bodyString())) } },
        "/api/breakpoints" bind PUT to { request -> answer { breakpoints(request) } },
    )

    override fun invoke(request: Request) = routes(request)

    @Synchronized
    private fun start(start: StartRequest): Response {
        session?.send(Command.STOP)
        val prepared = rego.compile(start.modules).prepare(start.query)
        val next = Session(prepared, start.input, start.data, start.breakpoints)
        session = next
        val snapshot = snapshotJson(next.start()).with(Str("input"), start.input ?: Null).with(Str("data"), start.data)
        return json(snapshot)
    }

    @Synchronized
    private fun command(command: Command): Response {
        val session = session ?: return error(CONFLICT, "no session: start a session first")
        return json(snapshotJson(session.send(command)))
    }

    @Synchronized
    private fun breakpoints(request: Request): Response {
        val session = session ?: return error(CONFLICT, "no session: start a session first")
        session.breakpoints = readBreakpoints(request.bodyString())
        return Response(NO_CONTENT)
    }
}

/** The response of [f], or the status 400 if the request is not correct: [f] throws a [RegoException] or an [IllegalArgumentException]. */
private fun answer(f: () -> Response): Response = try {
    f()
} catch (e: RegoException) {
    error(BAD_REQUEST, e.report)
} catch (e: IllegalArgumentException) {
    error(BAD_REQUEST, e.message ?: e.toString())
}

private fun json(v: Obj) = Response(OK).header("Content-Type", "application/json").body(JsonWriter.write(v, escapeHtml = false).toString())

private fun error(status: Status, message: String) = json(Obj.of("error" to Str(message))).status(status)
