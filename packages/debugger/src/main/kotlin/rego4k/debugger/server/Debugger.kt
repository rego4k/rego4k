package rego4k.debugger.server

import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Method.PUT
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.NO_CONTENT
import org.http4k.core.Status.Companion.OK
import org.http4k.routing.bind
import org.http4k.routing.path
import org.http4k.routing.routes
import rego4k.Rego
import rego4k.debugger.pages.Pages
import rego4k.debugger.sessions.Session
import rego4k.debugger.sessions.Sessions
import rego4k.encodings.JsonWriter
import rego4k.errors.RegoException
import rego4k.values.Null
import rego4k.values.Obj
import rego4k.values.Str

/**
 * The HTTP server of the debugger: the page (see [Pages]) and the API. The API holds the [sessions], one for each tab
 * of a browser. Each request and each response has a JSON body.
 *
 * - `POST /api/sessions` compiles the modules, and starts a session of the query (see [StartRequest]). The response is
 *   the snapshot at the first step (see [snapshotJson]), with the `session` id and the `input` and `data` documents.
 * - `POST /api/sessions/{id}/commands` with `{"command": "step_over"}` sends a command to the session. The response is
 *   the snapshot at the next pause or at the end. The commands are `step_into`, `step_over`, `step_out`, `continue`
 *   and `stop`.
 * - `PUT /api/sessions/{id}/breakpoints` with `[{"file": "policy.rego", "row": 7}]` sets the breakpoints of the session.
 *
 * A request that is not correct, for example a module with a parse error, gets the status 400 and `{"error": "..."}`.
 * A request for a session that the server does not hold gets the status 404.
 */
class Debugger(private val rego: Rego, private val pages: Pages, private val sessions: Sessions) : HttpHandler {
    private val routes = routes(
        "/" bind GET to { pages.response("index.html") },
        "/debugger.js" bind GET to { pages.response("debugger.js") },
        "/debugger.css" bind GET to { pages.response("debugger.css") },
        "/api/sessions" bind POST to { request -> answer { start(StartRequest.read(request.bodyString())) } },
        "/api/sessions/{id}/commands" bind POST to { request ->
            answer { session(request) { json(snapshotJson(it.send(readCommand(request.bodyString())))) } }
        },
        "/api/sessions/{id}/breakpoints" bind PUT to { request ->
            answer { session(request) { it.breakpoints = readBreakpoints(request.bodyString()); Response(NO_CONTENT) } }
        },
    )

    override fun invoke(request: Request) = routes(request)

    private fun start(start: StartRequest): Response {
        val prepared = rego.compile(start.modules).prepare(start.query)
        val session = Session(prepared, start.input, start.data, start.breakpoints)
        val id = sessions.add(session)
        val snapshot = snapshotJson(session.start())
            .with(Str("session"), Str(id))
            .with(Str("input"), start.input ?: Null)
            .with(Str("data"), start.data)
        return json(snapshot)
    }

    /** The response of [f] with the session of the [request], or the status 404 if the server does not hold it. */
    private fun session(request: Request, f: (Session) -> Response): Response {
        val session = request.path("id")?.let { sessions[it] } ?: return error(NOT_FOUND, "no such session: start a session again")
        return f(session)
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
