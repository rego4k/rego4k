package rego4k.server.debugger

import kotlinx.html.body
import kotlinx.html.head
import kotlinx.html.main
import kotlinx.html.nav
import kotlinx.html.title
import org.http4k.core.Filter
import org.http4k.core.NoOp
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Status.Companion.SEE_OTHER
import org.http4k.core.Status.Companion.UNAUTHORIZED
import org.http4k.webdriver.datastar.DatastarWebDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.openqa.selenium.By
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.caches.RegoCache
import rego4k.debugger.components.PageFrame
import rego4k.signing.verifier.bundles.BundleName
import rego4k.server.DecisionServer
import rego4k.server.bundles.HostedBundles
import rego4k.server.opa.OpaApi
import rego4k.stdlib.stdlib
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.writeText
import rego4k.re2.Re2Engine

/** The decision server with the debugger module below `/debugger`. */
class DebuggerModuleTest {
    /** The authentication filter: a request must have a bearer token. */
    private val authentication = Filter { next -> { request -> if (request.header("Authorization") == null) Response(UNAUTHORIZED) else next(request) } }

    private fun server(dir: Path): DecisionServer {
        dir.resolve("billing").createDirectories().resolve("policy.rego").writeText("package billing\n\nallow if input.amount < data.billing.limit\n")
        dir.resolve("billing/data.json").writeText("""{"limit": 100}""")
        dir.resolve("billing/examples").createDirectories().resolve("small.input.json").writeText("""{"amount": 5}""")
        val bundles = HostedBundles(
            Rego(Builtins.stdlib.pure(Re2Engine), cache = RegoCache()),
            { Bundle.of(listOf("authz/policy.rego" to "package authz\n\nallow := true\n".toByteArray())) },
            mapOf(BundleName("billing") to { Bundle.read(dir) }),
        )
        return DecisionServer(authentication, listOf(OpaApi.module(bundles), DebuggerModule.module(bundles)))
    }

    private fun get(path: String) = Request(GET, path).header("Authorization", "Bearer alice")

    /** The driver of the page of [handler] for the user alice. */
    private fun driver(handler: (Request) -> Response) = DatastarWebDriver({ request: Request ->
        // The driver sends a relative URL as it is. A browser resolves it against the URL of the page, as this does.
        val resolved = if (request.uri.path.startsWith("/")) request else request.uri(request.uri.path("/debugger/${request.uri.path}"))
        handler(resolved.header("Authorization", "Bearer alice"))
    })

    @Test
    fun `the debugger is below its path, behind the authentication filter, and the server has the other paths`(@TempDir dir: Path) {
        val handler = server(dir)
        assertEquals(UNAUTHORIZED, handler(Request(GET, "/debugger/")).status)
        val redirect = handler(get("/debugger"))
        assertEquals(SEE_OTHER, redirect.status)
        assertEquals("/debugger/", redirect.header("Location"))
        val page = handler(get("/debugger/"))
        assertEquals(OK, page.status)
        assertTrue(page.bodyString().contains("<title>Debugger - rego4k</title>"))
        assertTrue(handler(get("/debugger/datastar.js")).bodyString().startsWith("// Datastar v1.0.5"))
        val data = handler(Request(POST, "/v1/data/authz/allow").header("Authorization", "Bearer alice").body("""{"input": {}}"""))
        assertEquals("""{"result":true}""", data.bodyString())
    }

    @Test
    fun `the debugger starts with the modules and the data of a bundle, and replays its query`(@TempDir dir: Path) {
        val handler = server(dir)
        val driver = driver(handler)
        driver.get("/debugger/?bundle=billing&query=x%20%3A%3D%20data.billing.allow&input=%7B%22amount%22%3A%205%7D")
        assertTrue(driver.pageSource.contains("package billing"))
        driver.findElement(By.id("start")).click()
        assertEquals("Paused at step 1: Enter x = data.billing.allow", driver.findElement(By.id("status")).text)
        driver.findElement(By.id("continue")).click()
        assertTrue(driver.findElement(By.id("status")).text.startsWith("Done after")) { driver.findElement(By.id("status")).text }
        assertTrue(driver.findElement(By.id("result")).text.contains("\"x\": true")) { driver.findElement(By.id("result")).text }
    }

    @Test
    fun `the catalog is the bundles of the server, and a bundle opens with its example input`(@TempDir dir: Path) {
        val driver = driver(server(dir))
        driver.get("/debugger/")
        assertEquals(listOf("default", "billing"), driver.findElements(By.cssSelector("#catalog .name")).map { it.text })
        driver.findElements(By.cssSelector("#catalog li")).single { it.text.startsWith("billing") }.click()
        assertEquals(listOf("billing", "examples", "small.input.json", "data.json", "policy.rego"), driver.findElements(By.cssSelector("#explorer li")).map { it.text })
        assertEquals("data.billing", driver.findElement(By.id("query")).text)
        assertEquals("{\n  \"amount\": 5\n}", driver.findElement(By.id("input")).text)
    }

    @Test
    fun `the frame of the application is around the debugger`(@TempDir dir: Path) {
        val bundles = HostedBundles(Rego(Builtins.stdlib.pure(Re2Engine), cache = RegoCache()), { Bundle.read(dir) })
        val frame = PageFrame { debugger ->
            head { title("Policies"); debugger.head(this) }
            body { nav { +"Home" }; main { debugger.content(this) } }
        }
        val server = DecisionServer(Filter.NoOp, listOf(DebuggerModule.module(bundles, "/tools/debugger", frame)))
        val page = server(Request(GET, "/tools/debugger/")).bodyString()
        assertTrue(page.contains("<title>Policies</title>") && page.contains("<nav>Home</nav>") && page.contains("id=\"debugger\"")) { page }
    }

    @Test
    fun `a bundle that the server does not have gives 404`(@TempDir dir: Path) {
        val handler = server(dir)
        assertEquals(NOT_FOUND, handler(get("/debugger/?bundle=payroll")).status)
        assertEquals(NOT_FOUND, handler(get("/debugger/?bundle=a%2Fb")).status)
    }
}
