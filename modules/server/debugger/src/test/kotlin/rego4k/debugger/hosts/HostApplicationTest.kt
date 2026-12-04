package rego4k.debugger.hosts

import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.head
import kotlinx.html.id
import kotlinx.html.li
import kotlinx.html.main
import kotlinx.html.nav
import kotlinx.html.ol
import kotlinx.html.style
import kotlinx.html.title
import kotlinx.html.unsafe
import org.http4k.core.Filter
import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Status.Companion.SEE_OTHER
import org.http4k.core.Status.Companion.UNAUTHORIZED
import org.http4k.core.cookie.Cookie
import org.http4k.core.cookie.cookie
import org.http4k.core.then
import org.http4k.routing.bind
import org.http4k.routing.routes
import org.http4k.webdriver.datastar.DatastarWebDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.debugger.catalogs.BundleCatalog
import rego4k.debugger.catalogs.CatalogBundle
import rego4k.debugger.components.PageFrame
import rego4k.debugger.server.Debugger
import rego4k.debugger.signals.SourceFile
import rego4k.server.mounts.Mount
import rego4k.stdlib.stdlib
import rego4k.re2.Re2Engine

/**
 * A host application that does more than Rego mounts the debugger below a deep path of its own, with its own catalog of
 * policies, its own authentication filter and its own frame around the page: a navigation and breadcrumbs.
 */
class HostApplicationTest {
    private val prefix = "/tools/policies/debug"

    /** The catalog of the host: one bundle with an example input. */
    private val catalog = object : BundleCatalog {
        override fun bundles() = listOf(CatalogBundle("billing", null, "6c1f"))

        override fun files(name: String) = if (name != "billing") null else listOf(
            SourceFile("billing/policy.rego", "package billing\n\ndefault allow := false\n\nallow if input.amount < data.billing.limit\n"),
            SourceFile("billing/data.json", """{"limit": 100}"""),
            SourceFile("billing/examples/large.input.json", """{"amount": 500}"""),
        )
    }

    /** The frame of the host: a navigation, breadcrumbs, and the debugger in the main element. */
    private val frame = PageFrame { debugger ->
        head {
            title("Host: policies")
            style { unsafe { +"nav { background: navy; }" } }
            debugger.head(this)
        }
        body {
            nav {
                id = "host-nav"
                a("/home") { +"Home" }
            }
            ol {
                id = "breadcrumbs"
                li { a("/tools") { +"Tools" } }
                li { +"Debug" }
            }
            main { debugger.content(this) }
        }
    }

    /** The authentication filter of the host: a request must have a session cookie. */
    private val authentication = Filter { next -> { request -> if (request.cookie("session") == null) Response(UNAUTHORIZED) else next(request) } }

    private val application = routes(
        "/home" bind GET to { Response(OK).body("home") },
        authentication.then(Mount(prefix, Debugger(Rego(Builtins.Pure.stdlib(Re2Engine), cache = RegoCache()), catalog = catalog, frame = frame)).route),
    )

    private fun get(path: String) = Request(GET, path).cookie(Cookie("session", "alice"))

    @Test
    fun `the debugger is below the prefix, behind the filter of the host, next to the other routes of the host`() {
        assertEquals(UNAUTHORIZED, application(Request(GET, "$prefix/")).status)
        assertEquals("home", application(Request(GET, "/home")).bodyString())
        val redirect = application(get("$prefix?bundle=billing"))
        assertEquals(SEE_OTHER, redirect.status)
        assertEquals("$prefix/?bundle=billing", redirect.header("Location"))
        assertTrue(application(get("$prefix/datastar.js")).bodyString().startsWith("// Datastar v1.0.5"))
        assertEquals(OK, application(get("$prefix/rego-editor.js")).status)
        assertEquals(OK, application(get("$prefix/openapi.json")).status)
        assertEquals(NOT_FOUND, application(get("$prefix/?bundle=payroll")).status)
    }

    @Test
    fun `the page has the frame of the host, and a replay patches only the debugger`() {
        val driver = DatastarWebDriver({ request: Request ->
            // The driver sends a relative URL as it is. A browser resolves it against the URL of the page, as this does.
            val resolved = if (request.uri.path.startsWith("/")) request else request.uri(request.uri.path("$prefix/${request.uri.path}"))
            application(resolved.cookie(Cookie("session", "alice")))
        })
        driver.get("$prefix/?bundle=billing&query=x%20%3A%3D%20data.billing.allow")
        assertEquals("Host: policies", driver.title)
        assertTrue(driver.pageSource.contains("package billing"))
        driver.findElement(By.id("start")).click()
        assertEquals("Paused at step 1: Enter x = data.billing.allow", driver.findElement(By.id("status")).text)
        driver.findElement(By.id("continue")).click()
        assertTrue(driver.findElement(By.id("result")).text.contains("\"x\": false")) { driver.findElement(By.id("result")).text }
        assertEquals("Home", driver.findElement(By.id("host-nav")).text)
        assertEquals(2, driver.findElement(By.id("breadcrumbs")).findElements(By.tagName("li")).size)
    }
}
