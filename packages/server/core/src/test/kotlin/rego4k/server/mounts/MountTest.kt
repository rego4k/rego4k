package rego4k.server.mounts

import org.http4k.core.Filter
import org.http4k.core.NoOp
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Status.Companion.SEE_OTHER
import org.http4k.core.then
import org.http4k.routing.bind
import org.http4k.routing.routes
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import rego4k.server.DecisionServer
import rego4k.server.EchoModule

/** A host application mounts a server below a path of its own, next to its other routes and behind its own filter. */
class MountTest {
    /** The filter of the host: it adds a header to each response. */
    private val host = Filter { next -> { request -> next(request).header("X-Host", "yes") } }

    private val server = DecisionServer(Filter.NoOp, listOf(EchoModule.module))

    private val application = host.then(
        routes(
            "/home" bind GET to { Response(OK).body("home") },
            Mount("/tools/policies/opa", server).route,
        ),
    )

    @Test
    fun `the server answers below the prefix, and the host keeps its other routes and its filter`() {
        val data = application(Request(POST, "/tools/policies/opa/v1/echo/authz/allow").body("""{"input": 1}"""))
        assertEquals("""{"input":1,"path":"authz/allow"}""", data.bodyString())
        assertEquals("yes", data.header("X-Host"))
        assertEquals("""{"input":1,"path":"authz/allow"}""", application(Request(POST, "/tools/policies/opa/v1/echo/authz%2Fallow").body("""{"input": 1}""")).bodyString())
        assertEquals(OK, application(Request(GET, "/tools/policies/opa/openapi.json")).status)
        assertEquals("home", application(Request(GET, "/home")).bodyString())
        assertEquals(NOT_FOUND, application(Request(POST, "/v1/echo/authz/allow")).status)
        assertEquals(NOT_FOUND, application(Request(GET, "/tools/policies/opaque/openapi.json")).status)
    }

    @Test
    fun `a request to the prefix redirects to the prefix with a slash, with the same query`() {
        val response = application(Request(GET, "/tools/policies/opa?bundle=billing"))
        assertEquals(SEE_OTHER, response.status)
        assertEquals("/tools/policies/opa/?bundle=billing", response.header("Location"))
    }

    @Test
    fun `a prefix starts with a slash and does not end with one`() {
        assertThrows<IllegalArgumentException> { Mount("tools", server) }
        assertThrows<IllegalArgumentException> { Mount("/tools/", server) }
    }
}
