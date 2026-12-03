package rego4k.server.docs

import org.http4k.contract.bindContract
import org.http4k.contract.div
import org.http4k.contract.meta
import org.http4k.core.Filter
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.lens.Query
import org.http4k.lens.boolean
import rego4k.server.ServerModule
import rego4k.server.api.DocumentPaths
import rego4k.server.api.describeErrors
import rego4k.server.api.documentPath
import rego4k.server.api.receivingDataRequest

/** The modules that the tests describe. */
object TestModules {
    /** A module with two contract routes: `POST /v1/echo/{path}` with a body and a query parameter, and `GET /v1/ping`. */
    val echo = ServerModule(
        "echo",
        listOf(
            "/v1/echo" / documentPath meta {
                summary = "Echo the input"
                queries += Query.boolean().optional("pretty", "If true, the JSON of the response is indented")
                receivingDataRequest()
                describeErrors()
            } bindContract POST to { _ -> { request: Request -> Response(OK).body(request.bodyString()) } },
            "/v1/ping" meta { summary = "Ping the server" } bindContract GET to { _: Request -> Response(OK) },
        ),
        DocumentPaths.joined("/v1/echo"),
    )

    /**
     * A module with its own description at `/inner/openapi.json`, as the debugger has. Its schema `node` refers to
     * itself.
     */
    val inner = ServerModule("inner", emptyList(), Filter { next ->
        { request -> if (request.uri.path == "/inner/openapi.json") Response(OK).body(INNER_DESCRIPTION) else next(request) }
    })

    private val INNER_DESCRIPTION = """
        {
          "info": {"title": "inner", "version": "2", "description": "The actions of the inner module"},
          "paths": {
            "/api/tree": {
              "post": {
                "summary": "Give a tree",
                "responses": {"200": {"description": "OK", "content": {"application/json": {"schema": {"${'$'}ref": "#/components/schemas/node"}, "example": {"name": "root", "children": []}}}}}
              }
            }
          },
          "components": {"schemas": {"node": {"type": "object", "properties": {"name": {"type": "string"}, "children": {"type": "array", "items": {"${'$'}ref": "#/components/schemas/node"}}}}}}
        }
    """.trimIndent()
}
