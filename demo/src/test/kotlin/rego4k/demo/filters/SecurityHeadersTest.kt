package rego4k.demo.filters

import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.demo.Demo

class SecurityHeadersTest {
    private val demo = Demo()

    @Test
    fun `each response of the demo has the security headers and no CORS headers`() {
        val requests = listOf(
            Request(GET, "/"),
            Request(GET, "/debugger/"),
            Request(GET, "/debugger/datastar.js"),
            Request(GET, "/design-system/tokens.css"),
            Request(POST, "/v1/data/httpapi/authz/decision").body("{}"),
            Request(GET, "/no-such-page"),
        )
        for (request in requests) {
            val response = demo(request)
            assertEquals(SecurityHeaders.CONTENT_SECURITY_POLICY, response.header("Content-Security-Policy"), request.uri.path)
            assertEquals("nosniff", response.header("X-Content-Type-Options"), request.uri.path)
            assertEquals("strict-origin-when-cross-origin", response.header("Referrer-Policy"), request.uri.path)
            assertNull(response.header("Access-Control-Allow-Origin"), request.uri.path)
        }
    }

    @Test
    fun `no other site can show the demo in a frame`() {
        assertTrue(SecurityHeaders.CONTENT_SECURITY_POLICY.contains("frame-ancestors 'none'"))
    }
}
