package rego4k.demo.bundles

import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Response
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.http4k.routing.bind
import org.http4k.routing.path
import org.http4k.routing.routes

/**
 * The staff directory that the bundle `expenses` asks with `http.send`, in memory. `GET /employees/alice` gives
 * `{"name": "alice", "manager": "carol"}`. An employee that the directory does not have gives 404. The host of the URL
 * does not matter.
 */
object StaffDirectory : HttpHandler by routes(
    "/employees/{name}" bind GET to { request ->
        val name = request.path("name")
        when (val manager = MANAGERS[name]) {
            null -> Response(NOT_FOUND).header("Content-Type", "application/json").body("""{"error": "no such employee"}""")
            else -> Response(OK).header("Content-Type", "application/json").body("""{"name": "$name", "manager": "$manager"}""")
        }
    },
)

/** The manager of each employee. */
private val MANAGERS = mapOf("alice" to "carol", "bob" to "carol", "carol" to "erin")
