package rego4k.demo.crawlers

import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Status.Companion.OK
import org.http4k.webdriver.datastar.DatastarWebDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import rego4k.demo.Demo

class RobotsTest {
    private val demo = Demo()

    @Test
    fun `robots txt keeps the crawlers from the pages with state and from the REST API`() {
        val response = demo(Request(GET, "/robots.txt"))
        assertEquals(OK, response.status)
        assertEquals("text/plain; charset=utf-8", response.header("Content-Type"))
        val disallowed = response.bodyString().lines().filter { it.startsWith("Disallow: ") }.map { it.removePrefix("Disallow: ") }
        assertEquals(listOf("/debugger/", "/shaking/", "/policies/*/decisions", "/policies/*/signed-decisions", "/v1/", "/bundles/", "/openapi.json"), disallowed)
    }

    @Test
    fun `the pages with state have noindex, and the list and the pages of the policies do not`() {
        val driver = DatastarWebDriver(demo)
        fun noindex() = driver.findElements(By.cssSelector("meta[name=robots]")).map { it.getAttribute("content") }
        driver.get("/")
        assertEquals(emptyList<String>(), noindex())
        driver.findElement(By.linkText("RBAC for an HTTP API")).click()
        assertEquals("/policies/default", driver.currentUrl)
        assertEquals(emptyList<String>(), noindex())
        driver.findElement(By.id("decide")).click()
        assertEquals(listOf("noindex"), noindex())
        driver.findElement(By.linkText("Signed")).click()
        assertEquals(listOf("noindex"), noindex())
        for (page in listOf("Debugger", "Tree shaking")) {
            driver.findElements(By.cssSelector("#navigation a")).single { it.text == page }.click()
            assertEquals(listOf("noindex"), noindex(), page)
        }
    }
}
