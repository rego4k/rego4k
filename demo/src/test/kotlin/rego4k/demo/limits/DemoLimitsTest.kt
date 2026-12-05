package rego4k.demo.limits

import org.http4k.core.Filter
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.RequestSource
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Status.Companion.REQUEST_ENTITY_TOO_LARGE
import org.http4k.core.Status.Companion.SERVICE_UNAVAILABLE
import org.http4k.core.then
import org.http4k.webdriver.datastar.DatastarWebDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import rego4k.demo.Demo
import rego4k.demo.filters.ClientAddress
import rego4k.demo.filters.SecurityHeaders
import rego4k.demo.pages.TOKENS_PATH
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class DemoLimitsTest {
    @Test
    fun `the demo handles at most a few requests at the same time, and a request that waits too long gets 503`() {
        val inside = CountDownLatch(DemoLimits.CONCURRENT)
        val release = CountDownLatch(1)
        val handler = DemoLimits.filter(ClientAddress.SOCKET).then { _: Request ->
            inside.countDown()
            release.await()
            Response(OK)
        }
        val threads = Executors.newVirtualThreadPerTaskExecutor()
        try {
            val running = (1..DemoLimits.CONCURRENT).map { i -> threads.submit<Response> { handler(Request(GET, "/").source(RequestSource("10.0.0.$i"))) } }
            assertTrue(inside.await(10, TimeUnit.SECONDS))
            val busy = handler(Request(GET, "/").source(RequestSource("10.0.1.1")))
            assertEquals(SERVICE_UNAVAILABLE, busy.status)
            assertEquals("1", busy.header("Retry-After"))
            release.countDown()
            assertTrue(running.all { it.get(10, TimeUnit.SECONDS).status == OK })
        } finally {
            release.countDown()
            threads.shutdown()
        }
    }

    @Test
    fun `a busy demo rejects the pages, but still gives the files of a page, with the security headers`() {
        val busy = Demo(limits = Filter { { Response(SERVICE_UNAVAILABLE) } })
        val page = Demo()(Request(GET, "/debugger/")).bodyString()
        val scripts = Regex("src=\"([^\"]+)\"").findAll(page).map { "/debugger/" + it.groupValues[1] }.toList()
        assertTrue("/debugger/datastar.js" in scripts) { scripts.toString() }
        val styles = Regex("rel=\"stylesheet\" href=\"(/[^\"]+)\"").findAll(page).map { it.groupValues[1] }.toList()
        assertTrue(TOKENS_PATH in styles) { styles.toString() }
        for (path in scripts + scripts.map { it.replace("/debugger/", "/shaking/") } + styles) assertEquals(OK, busy(Request(GET, path)).status) { path }
        for (path in listOf("/", "/debugger/", "/debugger/datastar.js/x", "/v1/data/datastar.js")) assertEquals(SERVICE_UNAVAILABLE, busy(Request(GET, path)).status) { path }
        for (path in listOf("/", "/debugger/datastar.js")) assertEquals(SecurityHeaders.CONTENT_SECURITY_POLICY, busy(Request(GET, path)).header("Content-Security-Policy")) { path }
    }

    @Test
    fun `the demo rejects a body above the limit with 413`() {
        val body = "{\"input\": \"" + "x".repeat(DemoLimits.MAX_BODY) + "\"}"
        assertEquals(REQUEST_ENTITY_TOO_LARGE, Demo()(Request(POST, "/v1/data/httpapi/authz/decision").body(body)).status)
        assertEquals(OK, Demo()(Request(POST, "/v1/data/httpapi/authz/decision").body("{}")).status)
    }

    @Test
    fun `the debugger shows why it does not take an input above the limit`() {
        val driver = Browser(Demo()).driver
        val input = "\"" + "x".repeat(DemoLimits.EDITOR.fileSize) + "\""
        driver.get("/debugger/?bundle=default&input=" + URLEncoder.encode(input, Charsets.UTF_8))
        driver.findElement(By.id("start")).click()
        val status = driver.findElement(By.id("status")).text
        assertEquals("The input has ${input.length} characters. The debugger takes at most ${DemoLimits.EDITOR.fileSize} characters in a file.", status)
    }

    /** A browser on the [demo]. It resolves a relative URL against the URL of the page, as a browser does. */
    private class Browser(demo: Demo) {
        val driver: DatastarWebDriver = DatastarWebDriver({ request: Request ->
            demo(if (request.uri.path.startsWith("/")) request else request.uri(request.uri.path(URI(driver.currentUrl).resolve(request.uri.path).path)))
        })
    }
}
