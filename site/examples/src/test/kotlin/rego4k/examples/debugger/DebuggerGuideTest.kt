package rego4k.examples.debugger

import org.http4k.client.JavaHttpClient
import org.http4k.core.Filter
import org.http4k.core.Method.GET
import org.http4k.core.NoOp
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Status.Companion.UNAUTHORIZED
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.caches.RegoCache
import rego4k.debugger.components.PageFrame
import rego4k.engines.standard
import rego4k.examples.policies
import kotlin.io.path.readText
import rego4k.re2.Re2Engine

/** The programs of the guide "The debugger and the demo" (`site/content/pages/guides/debugger.md`). */
class DebuggerGuideTest {
    @Test
    fun `the debugger runs alone`() {
        startDebugger(0).use { server -> assertEquals(OK, JavaHttpClient()(Request(GET, "http://localhost:${server.port()}/")).status) }
    }

    @Test
    fun `the debugger is a page of a host application`() {
        val adminLogin = Filter { next -> { request -> if (request.header("Authorization") == null) Response(UNAUTHORIZED) else next(request) } }
        val application = adminPages(Rego.standard(Re2Engine, cache = RegoCache()), policies.resolve("authz.rego").readText(), adminLogin) { Response(OK).body("admin") }
        assertEquals(UNAUTHORIZED, application(Request(GET, "/admin/policies/debug/")).status)
        val page = application(Request(GET, "/admin/policies/debug/?bundle=authz&query=data.authz.allow").header("Authorization", "Bearer admin"))
        assertEquals(OK, page.status)
        assertTrue("Admin: policies" in page.bodyString())
        assertTrue("breadcrumbs" in page.bodyString())
        assertEquals("admin", application(Request(GET, "/admin")).bodyString())
    }

    @Test
    fun `the debugger is a module of the decision server`() {
        val server = serverWithDebugger(Rego.standard(Re2Engine, cache = RegoCache()), Filter.NoOp, PageFrame.DEFAULT)
        assertEquals(OK, server(Request(GET, "/debugger/?bundle=default")).status)
    }
}
