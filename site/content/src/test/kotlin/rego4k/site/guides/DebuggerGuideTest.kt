package rego4k.site.guides

import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.head
import kotlinx.html.li
import kotlinx.html.link
import kotlinx.html.main
import kotlinx.html.nav
import kotlinx.html.ol
import kotlinx.html.title
import org.http4k.client.JavaHttpClient
import org.http4k.core.Filter
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.NoOp
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Status.Companion.UNAUTHORIZED
import org.http4k.core.then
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
import rego4k.debugger.catalogs.BundleCatalog
import rego4k.debugger.catalogs.CatalogBundle
import rego4k.debugger.components.PageFrame
import rego4k.debugger.server.Debugger
import rego4k.debugger.signals.SourceFile
import rego4k.provided.provided
import rego4k.server.DecisionServer
import rego4k.server.bundles.HostedBundles
import rego4k.server.debugger.DebuggerModule
import rego4k.server.mounts.Mount
import rego4k.server.opa.OpaApi
import rego4k.stdlib.stdlib
import java.io.File

/** The examples of the guide "The debugger and the demo" (`pages/guides/debugger.md`). */
class DebuggerGuideTest {
    private val policies = File("src/test/kotlin/rego4k/site/guides/policies")

    @Test
    fun `the debugger runs alone`() {
        val port = 0
        // example debugger-alone
        val rego = Rego(Builtins.stdlib + Builtins.provided, cache = RegoCache(maxBytes = 64L * 1024 * 1024, maxEntries = 256))
        val server = Debugger(rego).asServer(SunHttp(port)).start()
        // example end
        server.use { assertEquals(OK, JavaHttpClient()(Request(GET, "http://localhost:${server.port()}/")).status) }
    }

    @Test
    fun `the debugger is a page of a host application`() {
        val rego = Rego(Builtins.stdlib, cache = RegoCache())
        val authzPolicy = File(policies, "authz.rego").readText()
        val adminLogin = Filter { next -> { request -> if (request.header("Authorization") == null) Response(UNAUTHORIZED) else next(request) } }
        val adminHome: HttpHandler = { Response(OK).body("admin") }
        // example debugger-host
        val catalog = object : BundleCatalog {
            override fun bundles() = listOf(CatalogBundle("authz", revision = "42", hash = "6c1f"))
            override fun files(name: String) = if (name != "authz") null else listOf(
                SourceFile("authz/policy.rego", authzPolicy),
                SourceFile("authz/examples/viewer-reads.input.json", """{"method": "GET", "user": {"roles": ["viewer"]}}"""),
            )
        }

        val frame = PageFrame { debugger ->
            head {
                title("Admin: policies")
                link(rel = "stylesheet", href = "/assets/admin.css")
                debugger.head(this)
            }
            body {
                nav { a("/admin") { +"Admin" }; a("/admin/policies") { +"Policies" } }
                ol("breadcrumbs") { li { a("/admin") { +"Admin" } }; li { +"Debug" } }
                main { debugger.content(this) }
            }
        }

        val debugger = Debugger(rego, catalog = catalog, frame = frame)
        val application = routes(
            "/admin" bind GET to adminHome,
            adminLogin.then(Mount("/admin/policies/debug", debugger).route),
        )
        // example end
        assertEquals(UNAUTHORIZED, application(Request(GET, "/admin/policies/debug/")).status)
        val page = application(Request(GET, "/admin/policies/debug/?bundle=authz&query=data.authz.allow").header("Authorization", "Bearer admin"))
        assertEquals(OK, page.status)
        assertTrue("Admin: policies" in page.bodyString())
        assertTrue("breadcrumbs" in page.bodyString())
    }

    @Test
    fun `the debugger is a module of the decision server`() {
        val frame = PageFrame.DEFAULT
        val authentication = Filter.NoOp
        val rego = Rego(Builtins.stdlib, cache = RegoCache())
        // example debugger-module
        val bundles = HostedBundles(rego, { Bundle.read(policies.toPath()) })
        val server = DecisionServer(authentication, listOf(OpaApi.module(bundles), DebuggerModule.module(bundles, "/debugger", frame)))
        // example end
        assertEquals(OK, server(Request(GET, "/debugger/?bundle=default")).status)
    }
}
