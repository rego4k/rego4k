package rego4k.site.guides

import org.http4k.client.JavaHttpClient
import org.http4k.contract.bindContract
import org.http4k.contract.meta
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
import org.http4k.core.then
import org.http4k.core.with
import org.http4k.routing.bind
import org.http4k.routing.routes
import org.http4k.server.SunHttp
import org.http4k.server.asServer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.caches.RegoCache
import rego4k.provided.provided
import rego4k.server.DecisionServer
import rego4k.server.ServerModule
import rego4k.server.bundles.HostedBundles
import rego4k.server.debugger.DebuggerModule
import rego4k.server.docs.ApiDocs
import rego4k.server.mounts.Mount
import rego4k.server.opa.OpaApi
import rego4k.server.signing.SignedDecisions
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.signer.SigningKey
import rego4k.signing.verifier.Key
import rego4k.signing.verifier.Principal
import rego4k.site.Artifacts
import rego4k.stdlib.stdlib
import java.io.File
import java.time.Instant
import java.time.InstantSource

/** The examples of the guide "Build a custom decision server" (`pages/guides/server.md`). */
class ServerGuideTest {
    private val bundleDirectory = File("src/test/kotlin/rego4k/site/guides/policies").toPath()

    /** The tokens of the clients, as the application checks them, for example the claims of a JWT. */
    private class Token(val issuer: String, val subject: String)

    private val tokens = mapOf("a secret token" to Token("https://login.example.com", "billing"))

    @Test
    fun `the build file names modules of the repository`() {
        val buildFile = $$"""
            // example server-build-file
            dependencies {
                implementation(platform("dev.rego4k:rego4k-bom:$rego4kVersion"))
                implementation("dev.rego4k:rego4k-server-policies")      // OPA's REST API
                implementation("dev.rego4k:rego4k-server-signing")       // signed decisions, if you need them
                implementation("dev.rego4k:rego4k-server-debugger")      // the debugger, if you need it
                implementation("dev.rego4k:rego4k-server-docs")          // the page of the OpenAPI descriptions
                implementation("dev.rego4k:rego4k-builtins-stdlib-provided")
            }
            // example end
        """
        assertEquals(emptyList<String>(), Artifacts.unknown(buildFile))
    }

    @Test
    fun `a server with OPA's API answers an OPA client`() {
        val authentication = Filter.NoOp
        val port = 0
        // example server-start
        val rego = Rego(Builtins.stdlib + Builtins.provided, cache = RegoCache(maxBytes = 64L * 1024 * 1024))
        val bundles = HostedBundles(rego, { Bundle.read(bundleDirectory) })
        val server = DecisionServer(authentication, listOf(OpaApi.module(bundles)))
        val running = server.asServer(SunHttp(port)).start()
        // example end
        running.use {
            val response = JavaHttpClient()(
                Request(POST, "http://localhost:${running.port()}/v1/data/authz/allow")
                    .body("""{"input": {"method": "GET", "user": {"roles": ["viewer"]}}}"""),
            )
            assertEquals(OK, response.status)
            assertEquals("""{"result":true}""", response.bodyString().replace(Regex("\\s"), ""))
        }
    }

    @Test
    fun `the authentication filter of the application checks each request and names the principal`() {
        // example server-authentication
        val authentication = Filter { next ->
            { request ->
                val token = request.header("Authorization")?.removePrefix("Bearer ")?.let(tokens::get)   // your own check
                if (token == null) Response(UNAUTHORIZED)
                else next(request.with(SignedDecisions.principal of Principal(token.issuer, token.subject)))
            }
        }
        // example end
        val certificates = File("../../modules/signing/verifier/src/test/kotlin/rego4k/signing/verifier/certificates")
        val leafKey = certificates.resolve("leaf.key")
        val chain = certificates.resolve("leaf.pem").readText() + certificates.resolve("intermediate.pem").readText()
        // The test certificates are valid from 2026 to 2036.
        val rego = Rego(Builtins.stdlib + Builtins.provided, clock = InstantSource.fixed(Instant.parse("2026-12-01T10:00:00Z")), cache = RegoCache())
        val bundles = HostedBundles(rego, { Bundle.read(bundleDirectory) })
        // example server-modules
        val signingKey = SigningKey("decisions-2026", Key(leafKey.readText(), SignatureAlgorithm.ES256), chain)
        val server = DecisionServer(
            authentication,
            listOf(
                ApiDocs.module(listOf("/openapi.json", "/debugger/openapi.json")),   // first: it reads the modules after it
                OpaApi.module(bundles),
                SignedDecisions.module(bundles, signingKey),
                DebuggerModule.module(bundles, "/debugger"),
            ),
        )
        // example end
        val request = Request(POST, "/v1/signed/data/authz/allow").body("""{"input": {"method": "GET", "user": {"roles": ["viewer"]}}}""")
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
        val bundles = HostedBundles(Rego(Builtins.stdlib), { reads++; Bundle.read(bundleDirectory) })
        // example server-own-module
        val reload = ServerModule(
            "reload",
            listOf(
                "/admin/reload" meta { summary = "Reads the default bundle again" } bindContract POST to { _: Request ->
                    bundles.reload()
                    Response(NO_CONTENT)
                },
            ),
        )
        val server = DecisionServer(Filter.NoOp, listOf(OpaApi.module(bundles), reload))
        // example end
        assertEquals(NO_CONTENT, server(Request(POST, "/admin/reload")).status)
        assertEquals(2, reads)
        assertTrue("/admin/reload" in server(Request(GET, "/openapi.json")).bodyString())
    }

    @Test
    fun `a host application serves the server below a path`() {
        val server = DecisionServer(Filter.NoOp, listOf(OpaApi.module(HostedBundles(Rego(Builtins.stdlib), { Bundle.read(bundleDirectory) }))))
        val hostFilter = Filter.NoOp
        val home: HttpHandler = { Response(OK).body("home") }
        // example server-mount
        val application = hostFilter.then(routes("/home" bind GET to home, Mount("/tools/policies/opa", server).route))
        // example end
        assertEquals("home", application(Request(GET, "/home")).bodyString())
        assertEquals(OK, application(Request(GET, "/tools/policies/opa/health")).status)
    }
}
