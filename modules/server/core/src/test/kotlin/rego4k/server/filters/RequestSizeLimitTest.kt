package rego4k.server.filters

import org.http4k.core.Body
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Status.Companion.REQUEST_ENTITY_TOO_LARGE
import org.http4k.core.then
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import java.io.InputStream

class RequestSizeLimitTest {
    private val echo = RequestSizeLimit(10).then { request: Request -> Response(OK).body(request.bodyString()) }

    @Test
    fun `a body in the limit gets to the handler`() {
        val response = echo(Request(POST, "/").body("0123456789"))
        assertEquals(OK, response.status)
        assertEquals("0123456789", response.bodyString())
        assertEquals(OK, echo(Request(POST, "/")).status)
    }

    @Test
    fun `a body above the limit gets 413`() {
        val response = echo(Request(POST, "/").body("0123456789a"))
        assertEquals(REQUEST_ENTITY_TOO_LARGE, response.status)
        assertEquals("The body of the request has more than 10 bytes.", response.bodyString())
    }

    @Test
    fun `a request with a large Content-Length gets 413 before the filter reads the body`() {
        var read = false
        val stream = object : InputStream() {
            override fun read(): Int {
                read = true
                return -1
            }
        }
        val response = echo(Request(POST, "/").header("Content-Length", "1000000000").body(Body(stream)))
        assertEquals(REQUEST_ENTITY_TOO_LARGE, response.status)
        assertFalse(read)
    }

    @Test
    fun `a stream without a Content-Length stops at the limit`() {
        var bytes = 0L
        val endless = object : InputStream() {
            override fun read(): Int {
                bytes++
                return 'x'.code
            }
        }
        assertEquals(REQUEST_ENTITY_TOO_LARGE, echo(Request(POST, "/").body(Body(endless))).status)
        assertEquals(true, bytes <= 11 + 8192, "the filter read $bytes bytes")
    }

    @Test
    fun `a false Content-Length does not let a large body through`() {
        assertEquals(REQUEST_ENTITY_TOO_LARGE, echo(Request(POST, "/").header("Content-Length", "2").body("0123456789abc")).status)
    }
}
