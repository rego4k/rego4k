package rego4k.server

import org.http4k.contract.bindContract
import org.http4k.contract.div
import org.http4k.contract.meta
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.http4k.core.with
import rego4k.ast.sources.Location
import rego4k.errors.RegoException
import rego4k.server.api.DocumentPaths
import rego4k.server.api.dataRequest
import rego4k.server.api.describeErrors
import rego4k.server.api.document
import rego4k.server.api.documentPath
import rego4k.server.api.errors.ApiError
import rego4k.server.api.receivingDataRequest
import rego4k.values.*

/**
 * A module of the tests of the server, with the plumbing of the contract: `POST /v1/echo/{path}` gives the path of the
 * document and the input of the body, `GET /v1/missing` throws an `ApiError`, and `GET /v1/parse` a `RegoException`.
 */
object EchoModule {
    val module = ServerModule(
        "echo",
        listOf(
            "/v1/echo" / documentPath meta {
                summary = "Echo the path and the input"
                receivingDataRequest()
                describeErrors()
            } bindContract POST to { path ->
                { request: Request -> Response(OK).with(document of Obj.of("path" to Str(path), "input" to (dataRequest(request).input ?: Null))) }
            },
            "/v1/missing" meta { summary = "Not found" } bindContract GET to { _: Request -> throw ApiError(NOT_FOUND, ApiError.NOT_FOUND, "no such thing") },
            "/v1/parse" meta { summary = "A parse error" } bindContract GET to { _: Request -> throw RegoException.parse(Location("", 1, 2), "unexpected eof token") },
        ),
        DocumentPaths.joined("/v1/echo"),
    )
}
