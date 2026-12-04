package rego4k.server.shaking

import kotlinx.html.body
import kotlinx.html.head
import kotlinx.html.id
import kotlinx.html.main
import kotlinx.html.nav
import kotlinx.html.title
import org.http4k.core.Filter
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.NoOp
import org.http4k.core.Request
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Status.Companion.SEE_OTHER
import org.http4k.webdriver.datastar.DatastarWebDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import rego4k.debugger.components.PageFrame
import rego4k.server.DecisionServer
import rego4k.server.shaking.pages.STYLES
import rego4k.server.shaking.pages.ShakingModel
import rego4k.server.styles.Tokens
import rego4k.signing.verifier.bundles.BundleName

/** The tree shaking page below `/shaking/`, in the Datastar web driver. */
class ShakingPageTest {
    private val server = ShakingServers.server()

    private val driver: DatastarWebDriver = DatastarWebDriver({ request: Request ->
        // The driver sends a relative URL as it is. A browser resolves it against the URL of the page, as this does.
        server(if (request.uri.path.startsWith("/")) request else request.uri(request.uri.path("/shaking/${request.uri.path}")))
    })

    private fun text(id: String) = driver.findElement(By.id(id)).text

    private fun texts(selector: String) = driver.findElements(By.cssSelector(selector)).map { it.text }

    /** The rows of the code view, as the text of each line without its number. */
    private fun lines(selector: String) = driver.findElements(By.cssSelector("#code $selector .text")).map { it.text.trim() }

    @Test
    fun `each colour, font family and radius of the page comes from a design token, and a host stylesheet comes after them`() {
        assertEquals(emptyList<String>(), Tokens.literals(STYLES))
        val page = TreeShaking.module(ShakingServers.bundles(), tokens = Tokens(listOf("/brand/tokens.css")))
        val html = DecisionServer(Filter.NoOp, listOf(page))(Request(GET, "/shaking/")).bodyString()
        assertTrue(html.indexOf(Tokens.DEFAULT_CSS) in 0 until html.indexOf("""<link rel="stylesheet" href="/brand/tokens.css">""")) { html }
    }

    @Test
    fun `the page shows the files of the dry run, with each deleted line marked and each removed file struck through`() {
        driver.get("/shaking/?bundle=default&entrypoint=authz/allow")
        assertEquals("Tree shaking - rego4k", driver.title)
        assertEquals(listOf("policy.rego", "roles.rego", "time.rego", "data.json"), texts("#explorer li.file"))
        assertEquals(listOf("time.rego"), texts("#explorer li.removed"))
        assertEquals("policy.rego", driver.findElement(By.cssSelector("#explorer li.focused")).text)
        assertEquals(listOf("import data.lib.time", "", "deny if time.weekend"), lines(".line.deleted"))
        assertTrue(text("status").startsWith("Tree shaking for authz/allow keeps 11 lines, deletes 10 and adds 3.")) { text("status") }
        assertEquals(listOf("11", "10", "3", "3", "1"), listOf("kept-lines", "deleted-lines", "added-lines", "kept-files", "removed-files").map(::text))
        assertTrue("internal.member_2" in texts("#builtins li"))
        assertEquals(3, driver.findElements(By.cssSelector("#legend .line")).size)
    }

    @Test
    fun `a click on a file shows it, and the switch shows the shaken text`() {
        driver.get("/shaking/?entrypoint=authz/allow")
        driver.findElements(By.cssSelector("#explorer li.file")).single { it.text == "data.json" }.click()
        assertEquals("roles/data.json: 0 lines kept, 1 deleted, 3 added", text("file-title"))
        assertEquals(listOf("""{"admins": ["alice"], "auditors": ["bob"]}"""), lines(".line.deleted"))
        assertEquals(listOf("{", """"admins": ["alice"]""", "}"), lines(".line.added"))
        assertEquals(listOf("+", "+", "+"), driver.findElements(By.cssSelector("#code .line.added .number")).map { it.text })
        driver.findElement(By.id("view-shaken")).click()
        assertEquals("Shaken", driver.findElement(By.cssSelector(".views button.chosen")).text)
        assertEquals(listOf("{", """"admins": ["alice"]""", "}"), lines(".line"))
        assertEquals(0, driver.findElements(By.cssSelector("#code .line.deleted")).size)
        driver.findElements(By.cssSelector("#explorer li.file")).single { it.text == "time.rego" }.click()
        assertEquals("The shaken bundle does not have this file.", text("code"))
    }

    @Test
    fun `the form shakes the bundle for the entrypoints that the user types, and shows the error of an entrypoint with no rules`() {
        driver.get("/shaking/")
        assertEquals("authz/allow", driver.findElement(By.id("entrypoints")).getAttribute("value"))
        assertTrue(text("status").startsWith("Tree shaking for authz/allow keeps")) { text("status") }
        type("")
        driver.findElement(By.id("shake")).click()
        assertEquals("authz/allow", driver.findElement(By.id("entrypoints")).getAttribute("value"))
        assertTrue(text("status").startsWith("Tree shaking for authz/allow keeps")) { text("status") }
        assertEquals(listOf("authz", "authz/allow", "authz/deny", "lib/roles", "lib/roles/can_audit", "lib/roles/is_admin", "lib/time", "lib/time/weekend"),
            driver.findElements(By.cssSelector("#entrypoint-list option")).map { it.getAttribute("value") })
        type("authz/allow authz/deny")
        driver.findElement(By.id("shake")).click()
        assertTrue(text("status").startsWith("Tree shaking for authz/allow authz/deny")) { text("status") }
        assertEquals(emptyList<String>(), texts("#explorer li.removed"))
        type("authz/nothing")
        driver.findElement(By.id("shake")).click()
        assertEquals("the bundle has no rules and no data at the entrypoint authz/nothing", text("status"))
        assertEquals(0, driver.findElements(By.id("explorer")).size)
    }

    /** Replaces the text of the field of the entrypoints with the [text], as a user types it. */
    private fun type(text: String) {
        val field = driver.findElement(By.id("entrypoints"))
        field.clear()
        field.sendKeys(text)
    }

    @Test
    fun `the page of another bundle, a redirect to the page, and 404 for a bundle that the server does not have`() {
        driver.get("/shaking/?bundle=billing&entrypoint=billing/allow")
        assertEquals(listOf("policy.rego"), texts("#explorer li.file"))
        assertEquals(SEE_OTHER, server(Request(GET, "/shaking")).status)
        assertEquals(NOT_FOUND, server(Request(GET, "/shaking/?bundle=payroll")).status)
        assertEquals(NOT_FOUND, server(Request(GET, "/shaking/?bundle=a%2Fb")).status)
        assertEquals(OK, server(Request(GET, "/shaking/datastar.js")).status)
        assertEquals(BAD_REQUEST, server(Request(POST, "/shaking/api/shake").body("{}")).status)
    }

    @Test
    fun `the frame of the application is around the page`() {
        val frame = PageFrame { page ->
            head { title("${page.title} - Admin"); page.head(this) }
            body { nav { id = "host-nav"; +"Home" }; main { page.content(this) } }
        }
        val hosted = DecisionServer(Filter.NoOp, listOf(TreeShaking.module(ShakingServers.bundles(), "/tools/shaking", frame)))
        val page = hosted(Request(GET, "/tools/shaking/?entrypoint=authz/allow")).bodyString()
        assertTrue(page.contains("<title>Tree shaking - Admin</title>") && page.contains("<nav id=\"host-nav\">Home</nav>") && page.contains("id=\"shaking\"")) { page }
    }

    @Test
    fun `the page opens on the default bundle, or on the first bundle that the host gives`() {
        driver.get("/shaking/")
        assertEquals("default", driver.findElement(By.cssSelector("#bundle option[selected]")).text)
        val hosted = DecisionServer(Filter.NoOp, listOf(TreeShaking.module(ShakingServers.bundles(), firstBundle = BundleName("billing"))))
        val billing = DatastarWebDriver({ request: Request -> hosted(if (request.uri.path.startsWith("/")) request else request.uri(request.uri.path("/shaking/${request.uri.path}"))) })
        billing.get("/shaking/")
        assertEquals("billing", billing.findElement(By.cssSelector("#bundle option[selected]")).text)
        assertTrue(billing.findElement(By.id("status")).text.startsWith("Tree shaking for billing/audit keeps")) { billing.findElement(By.id("status")).text }
    }

    @Test
    fun `the example entrypoints of the manifest come first, and the first one is the default entrypoint`() {
        driver.get("/shaking/?bundle=billing")
        assertTrue(text("status").startsWith("Tree shaking for billing/audit keeps")) { text("status") }
        assertEquals(listOf("billing/audit", "billing", "billing/allow"), driver.findElements(By.cssSelector("#entrypoint-list option")).map { it.getAttribute("value") })
    }

    @Test
    fun `the default entrypoint is the first rule allow, or else the first entrypoint outside a test package`() {
        assertEquals("b/allow", ShakingModel.defaultEntrypoint(listOf("a", "a/deny", "b", "b/allow", "c/allow")))
        assertEquals("a", ShakingModel.defaultEntrypoint(listOf("a", "a/deny")))
        assertEquals("b/deny", ShakingModel.defaultEntrypoint(listOf("a_test", "a_test/test_x", "b/deny")))
        assertEquals(null, ShakingModel.defaultEntrypoint(emptyList()))
    }
}
