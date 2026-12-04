package rego4k.demo.filters

import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.RequestSource
import org.http4k.core.Response
import org.http4k.core.Status
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Status.Companion.TOO_MANY_REQUESTS
import org.http4k.core.then
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Duration

class ClientRateLimitTest {
    private fun limited(clients: ClientAddress, maxClients: Int = 10) =
        ClientRateLimit(clients, requests = 2, period = Duration.ofMinutes(1), maxClients = maxClients).then { _: Request -> Response(OK) }

    private fun from(address: String) = Request(GET, "/").source(RequestSource(address))

    private fun statuses(handler: (Request) -> Response, request: Request, times: Int): List<Status> = (1..times).map { handler(request).status }

    @Test
    fun `a client above the limit gets 429 with Retry-After, and another client is not limited`() {
        val handler = limited(ClientAddress.SOCKET)
        assertEquals(listOf(OK, OK, TOO_MANY_REQUESTS), statuses(handler, from("10.0.0.1"), 3))
        val retry = handler(from("10.0.0.1")).header("Retry-After")!!.toLong()
        assertEquals(true, retry in 1..60, "Retry-After: $retry")
        assertEquals(OK, handler(from("10.0.0.2")).status)
    }

    @Test
    fun `behind Heroku, the client is the last address of X-Forwarded-For, so a client cannot choose its address`() {
        val handler = limited(ClientAddress.HEROKU)
        val spoofed = (1..3).map { handler(from("10.9.9.9").header("X-Forwarded-For", "192.0.2.$it, 203.0.113.7")).status }
        assertEquals(listOf(OK, OK, TOO_MANY_REQUESTS), spoofed)
        assertEquals("203.0.113.7", ClientAddress.HEROKU.of(from("10.9.9.9").header("X-Forwarded-For", "192.0.2.1,203.0.113.7")))
        assertEquals("10.9.9.9", ClientAddress.HEROKU.of(from("10.9.9.9")))
        assertEquals("unknown", ClientAddress.SOCKET.of(Request(GET, "/")))
    }

    @Test
    fun `the filter keeps the limiters of the clients with the latest requests only`() {
        val handler = limited(ClientAddress.SOCKET, maxClients = 2)
        assertEquals(listOf(OK, OK, TOO_MANY_REQUESTS), statuses(handler, from("10.0.0.1"), 3))
        handler(from("10.0.0.2"))
        handler(from("10.0.0.3"))
        // The filter forgot 10.0.0.1, so it gets a new limiter.
        assertEquals(OK, handler(from("10.0.0.1")).status)
    }
}
