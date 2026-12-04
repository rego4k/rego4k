package rego4k.demo.limits

import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Status.Companion.REQUEST_ENTITY_TOO_LARGE
import org.http4k.webdriver.datastar.DatastarWebDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import rego4k.demo.Demo
import java.net.URI
import java.net.URLEncoder

class DemoLimitsTest {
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
