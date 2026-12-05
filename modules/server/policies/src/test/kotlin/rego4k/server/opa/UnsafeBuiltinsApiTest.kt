package rego4k.server.opa

import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.OK
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.caches.RegoCache
import rego4k.httpsend.httpSend
import rego4k.impure.stdlib
import rego4k.provided.stdlib
import rego4k.re2.Re2Engine
import rego4k.server.DecisionServer
import rego4k.server.TestServers
import rego4k.server.api.UnsafeBuiltins
import rego4k.server.bundles.HostedBundles
import rego4k.stdlib.stdlib
import rego4k.yaml.yaml
import java.time.InstantSource

/**
 * A query of a client cannot call `http.send` by default (GHSA-f524-rf33-2jjr). A trusted operator can give
 * `UnsafeBuiltins.DANGEROUSLY_ALLOW_ALL` to `OpaApi.module`, so the same query is accepted. The `http.send` of these
 * tests sends each request to an in-memory handler, so no test makes a real request.
 */
class UnsafeBuiltinsApiTest {
    /** An in-memory `http.send`: it answers each request with `{"ok": true}`, so no request leaves the process. */
    private val handler = { _: Request -> Response(OK).header("Content-Type", "application/json").body("""{"ok": true}""") }

    // The in-memory http.send comes last, so it replaces the http.send of Builtins.Impure.stdlib (java.net.http).
    private val rego = Rego(
        Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib + Builtins.Impure.stdlib + Builtins.yaml + Builtins.httpSend(handler),
        clock = InstantSource.fixed(TestServers.timestamp), cache = RegoCache(),
    )
    private val bundles = HostedBundles(rego, { Bundle.read(TestServers.bundle) })

    private fun server(unsafeBuiltins: UnsafeBuiltins) =
        DecisionServer(TestServers.authentication, listOf(OpaApi.module(bundles, unsafeBuiltins)))

    private fun post(path: String, body: String) = Request(POST, path).header("Authorization", "Bearer alice").body(body)

    private val queryBody = """{"query": "x := http.send({\"method\": \"get\", \"url\": \"http://example.com/\"}).body.ok"}"""
    private val compileBody = """{"query": "http.send({\"method\": \"get\", \"url\": input.url})"}"""

    @Test
    fun `the Query API rejects http_send by default`() {
        val response = server(UnsafeBuiltins())(post("/v1/query", queryBody))
        assertEquals(BAD_REQUEST, response.status)
        assertTrue("rego_type_error" in response.bodyString()) { response.bodyString() }
    }

    @Test
    fun `the Query API accepts http_send with the opt-out`() {
        val response = server(UnsafeBuiltins.DANGEROUSLY_ALLOW_ALL)(post("/v1/query", queryBody))
        assertEquals(OK, response.status, response.bodyString())
        assertEquals("""{"result":[{"x":true}]}""", response.bodyString())
    }

    @Test
    fun `the Compile API rejects http_send by default`() {
        val response = server(UnsafeBuiltins())(post("/v1/compile", compileBody))
        assertEquals(BAD_REQUEST, response.status)
        assertTrue("rego_type_error" in response.bodyString()) { response.bodyString() }
    }

    @Test
    fun `the Compile API accepts http_send with the opt-out`() {
        val response = server(UnsafeBuiltins.DANGEROUSLY_ALLOW_ALL)(post("/v1/compile", compileBody))
        assertEquals(OK, response.status, response.bodyString())
        assertTrue("\"result\"" in response.bodyString()) { response.bodyString() }
    }
}
