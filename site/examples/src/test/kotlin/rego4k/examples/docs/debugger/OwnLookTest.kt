package rego4k.examples.docs.debugger

import org.http4k.webdriver.datastar.DatastarWebDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import rego4k.Rego
import rego4k.caches.RegoCache
import rego4k.engines.standard
import rego4k.re2.Re2Engine

/**
 * The program of the section "Your own look" of the docs page "The debugger" (`site/content/pages/docs/debugger.md`).
 * `DatastarWebDriver` runs the Datastar attributes of the page, and sends each action to the debugger in the same process.
 */
class OwnLookTest {
    private val driver = DatastarWebDriver(ownLook(Rego.standard(Re2Engine, cache = RegoCache()))).apply { get("/") }

    private fun buttons() = driver.findElements(By.cssSelector("button.my-button"))

    private fun status() = driver.findElement(By.id("status")).text

    @Test
    fun `the first view has the frame of the application and a plain Debug button`() {
        assertEquals("Policies - My application", driver.title)
        assertEquals("My application", driver.findElement(By.tagName("header")).text)
        assertTrue("--accent: #0b7a53" in driver.findElement(By.tagName("main")).getDomAttribute("style").orEmpty())
        assertEquals(listOf("Debug"), buttons().map { it.text })
        assertEquals("Write a policy, an input and a query. Then click Debug.", status())
    }

    @Test
    fun `a click on Debug pauses at the first step, and the plain buttons step through the query`() {
        val query = driver.findElement(By.id("query"))
        query.clear()
        query.sendKeys("x := data.app.allow")
        driver.findElement(By.id("start")).click()
        assertEquals("Paused at step 1: Enter x = data.app.allow", status())
        assertEquals(listOf("Step back", "Step into", "Step over", "Step out", "Continue", "Edit"), buttons().map { it.text })
        assertFalse(driver.findElement(By.id("step_back")).isEnabled)
        driver.findElement(By.id("continue")).click()
        assertTrue("\"x\": true" in driver.findElement(By.id("result")).text, driver.findElement(By.id("result")).text)
        assertEquals("My application", driver.findElement(By.tagName("header")).text)
    }

    @Test
    fun `a click on Debug with an empty query gives the parse error, and the page stays in the edit mode`() {
        driver.findElement(By.id("query")).clear()
        driver.findElement(By.id("start")).click()
        assertEquals("1 error occurred: 1:1: rego_parse_error: unexpected eof token", status())
        assertEquals(listOf("Debug"), buttons().map { it.text })
    }
}
