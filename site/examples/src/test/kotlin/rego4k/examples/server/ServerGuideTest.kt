package rego4k.examples.server

import org.http4k.client.JavaHttpClient
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.NoOp
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.NO_CONTENT
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Status.Companion.UNAUTHORIZED
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.caches.RegoCache
import rego4k.engines.standard
import rego4k.examples.policies
import rego4k.provided.provided
import rego4k.server.bundles.HostedBundles
import rego4k.stdlib.stdlib
import java.nio.file.Path
import java.time.Instant
import java.time.InstantSource
import kotlin.io.path.readText
import rego4k.re2.Re2Engine

/** The programs of the guide "Build a custom decision server" (`site/content/pages/guides/server.md`). */
class ServerGuideTest {
    private val viewerReads = """{"input": {"method": "GET", "user": {"roles": ["viewer"]}}}"""

    @Test
    fun `a server with OPA's API answers an OPA client`() {
        startDecisionServer(0, Filter.NoOp).use { running ->
            val response = JavaHttpClient()(Request(POST, "http://localhost:${running.port()}/v1/data/authz/allow").body(viewerReads))
            assertEquals(OK, response.status)
            assertEquals("""{"result":true}""", response.bodyString().replace(Regex("\\s"), ""))
        }
    }

    @Test
    fun `the authentication filter of the application checks each request and names the principal`() {
        val certificates = Path.of("../../modules/signing/verifier/src/test/kotlin/rego4k/signing/verifier/certificates")
        val chain = certificates.resolve("leaf.pem").readText() + certificates.resolve("intermediate.pem").readText()
        // The test certificates are valid from 2026 to 2036.
        val rego = Rego(Builtins.stdlib.pure(Re2Engine) + Builtins.stdlib.provided, clock = InstantSource.fixed(Instant.parse("2026-12-01T10:00:00Z")), cache = RegoCache())
        val authentication = authentication(mapOf("a secret token" to Token("https://login.example.com", "billing")))
        val server = decisionServer(authentication, HostedBundles(rego, { Bundle.read(policies) }), certificates.resolve("leaf.key"), chain)
        val request = Request(POST, "/v1/signed/data/authz/allow").body(viewerReads)
        assertEquals(UNAUTHORIZED, server(request).status)
        val signed = server(request.header("Authorization", "Bearer a secret token"))
        assertEquals(OK, signed.status, signed.bodyString())
        assertTrue("payloadType" in signed.bodyString())
        assertEquals(OK, server(Request(GET, "/openapi").header("Authorization", "Bearer a secret token")).status)
        assertEquals(OK, server(Request(GET, "/debugger/").header("Authorization", "Bearer a secret token")).status)
    }

    @Test
    fun `a module of your own adds a route to the contract of the server`() {
        var reads = 0
        val server = serverWithReload(HostedBundles(Rego.standard(Re2Engine), { reads++; Bundle.read(policies) }))
        assertEquals(NO_CONTENT, server(Request(POST, "/admin/reload")).status)
        assertEquals(2, reads)
        assertTrue("/admin/reload" in server(Request(GET, "/openapi.json")).bodyString())
    }

    @Test
    fun `a host application serves the server below a path`() {
        val home: HttpHandler = { Response(OK).body("home") }
        val application = hostApplication(Filter.NoOp, home, serverWithReload(HostedBundles(Rego.standard(Re2Engine), { Bundle.read(policies) })))
        assertEquals("home", application(Request(GET, "/home")).bodyString())
        assertEquals(OK, application(Request(GET, "/tools/policies/opa/health")).status)
    }
}
