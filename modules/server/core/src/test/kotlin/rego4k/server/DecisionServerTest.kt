package rego4k.server

import org.http4k.core.Filter
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Status.Companion.UNAUTHORIZED
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.encodings.JsonReader
import rego4k.values.*

/** A server has the routes of its modules in one contract, behind the authentication filter of the application. */
class DecisionServerTest {
    /** The filter of the tests: a request must have a bearer token. */
    private val authentication = Filter { next -> { request -> if (request.header("Authorization") == null) Response(UNAUTHORIZED) else next(request) } }

    private val server = DecisionServer(authentication, listOf(EchoModule.module))

    private fun authenticated(request: Request) = request.header("Authorization", "Bearer alice")

    private fun json(response: Response) = JsonReader.parse(response.bodyString())

    @Test
    fun `the filter of a module joins the parts of the path of a document, and the route reads the body`() {
        for (path in listOf("/v1/echo/a/b/c", "/v1/echo/a%2Fb%2Fc")) {
            val response = server(authenticated(Request(POST, path).body("""{"input": 1}""")))
            assertEquals(OK, response.status, path)
            assertEquals(JsonReader.parse("""{"path": "a/b/c", "input": 1}"""), json(response), path)
        }
    }

    @Test
    fun `the authentication filter wraps each route and the OpenAPI description`() {
        assertEquals(UNAUTHORIZED, server(Request(POST, "/v1/echo/a").body("{}")).status)
        assertEquals(UNAUTHORIZED, server(Request(GET, "/openapi.json")).status)
        val paths = (json(server(authenticated(Request(GET, "/openapi.json")))) as Obj)["paths"] as Obj
        assertEquals(setOf("/v1/echo/{path}", "/v1/missing", "/v1/parse").map(::Str).toSet(), paths.keys.toSet())
    }

    @Test
    fun `an ApiError, a RegoException and a body that is not valid give OPA's error body`() {
        val missing = server(authenticated(Request(GET, "/v1/missing")))
        assertEquals(NOT_FOUND, missing.status)
        assertEquals(JsonReader.parse("""{"code": "resource_not_found", "message": "no such thing"}"""), json(missing))
        val parse = server(authenticated(Request(GET, "/v1/parse")))
        assertEquals(BAD_REQUEST, parse.status)
        assertEquals(Str("error(s) occurred while parsing query"), (json(parse) as Obj)["message"])
        val body = server(authenticated(Request(POST, "/v1/echo/a").body("[1]")))
        assertEquals(BAD_REQUEST, body.status)
        assertEquals(Str("body contains malformed input document: json: cannot unmarshal array into Go value of type types.alias"), (json(body) as Obj)["message"])
    }

    @Test
    fun `a request that no route matches gets 404, and two modules cannot have the same name`() {
        assertEquals(NOT_FOUND, server(authenticated(Request(GET, "/v1/echo/a"))).status)
        assertEquals(NOT_FOUND, server(authenticated(Request(GET, "/elsewhere"))).status)
        assertThrows<IllegalArgumentException> { DecisionServer(authentication, listOf(EchoModule.module, EchoModule.module)) }
    }
}
