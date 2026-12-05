package rego4k.demo.phones

import org.http4k.core.Filter
import org.http4k.core.NoOp
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import rego4k.debugger.browser.Browser
import rego4k.demo.BrowserTest.Companion.click
import rego4k.demo.BrowserTest.Companion.open
import rego4k.demo.BrowserTest.Companion.serve
import rego4k.demo.Demo
import java.io.File

/** The demo on a phone: a headless browser (see [Browser]) with a window of 390 x 750 px. */
class PhoneTest {
    private val server = serve(Demo(limits = Filter.NoOp))
    private val base = "http://localhost:${server.address.port}"
    private lateinit var browser: Browser

    @BeforeEach
    fun start(@TempDir storage: File) {
        browser = Browser(storage)
        browser.resize(390, 750)
    }

    @AfterEach
    fun stop() = server.stop(0)

    @Test
    fun `after Debug, the current line of the policy and the step buttons are in view, and a step moves the line`() {
        browser.open(base, "/policies/documents")
        browser.open(base, browser.text("document.getElementById('open-debugger').getAttribute('href')"))
        browser.click("start", "document.querySelector('main.replaying') !== null")
        browser.waitUntil("${inView("#code .line.current .number")} && scrollY > 0")
        assertEquals(emptyList<String>(), hidden(BUTTONS))
        val first = line()
        val scroll = browser.text("scrollY")
        browser.click("step_into", "document.querySelector('#code .line.current .number').textContent !== '$first'")
        assertNotEquals(first, line())
        browser.waitUntil(inView("#code .line.current .number"))
        assertEquals(scroll, browser.text("scrollY"))

        // The panels are below the code. The page scrolls to them, and the step buttons stay in view.
        browser.eval("document.getElementById('breakpoint-list-section').scrollIntoView({block: 'center'})")
        browser.waitUntil("scrollY > $scroll")
        assertEquals(emptyList<String>(), hidden(BUTTONS))
        assertEquals("", browser.errors())
    }

    @Test
    fun `the navigation is one row, and its menu opens the pages and has the control of the theme`() {
        for (path in listOf("/", "/debugger/", "/shaking/", "/openapi")) {
            browser.open(base, path)
            assertTrue(browser.text("document.getElementById('navigation').offsetHeight").toInt() < 70) { path }
            assertEquals(listOf("menu"), hidden(listOf("menu-button", "menu"))) { path }
            assertEquals("menu false", menuButton())
            browser.click("menu-button", inView("#theme-dark"))
            assertEquals("menu true", menuButton())
            browser.click("theme-dark", "document.documentElement.dataset.theme === 'dark'")
            browser.eval("document.getElementById('theme-dark').dispatchEvent(new KeyboardEvent('keydown', {key: 'Escape', bubbles: true}))")
            browser.waitUntil("document.getElementById('menu').offsetHeight === 0")
            assertEquals("menu false", menuButton())
            browser.click("menu-button", inView("#menu a"))
            browser.eval("[...document.querySelectorAll('#menu a')].find(a => a.textContent === 'Tree shaking').click()")
            browser.waitUntil("location.pathname === '/shaking/' && document.readyState === 'complete'")
        }
    }

    /** The element that the button of the menu controls, and if it is open, as a screen reader says it. */
    private fun menuButton() = browser.text("(b => b.getAttribute('aria-controls') + ' ' + b.getAttribute('aria-expanded'))(document.getElementById('menu-button'))")

    private fun line() = browser.text("document.querySelector('#code .line.current .number').textContent")

    /** The ids that are not in view, of the elements with the [ids]. */
    private fun hidden(ids: List<String>) = ids.filter { browser.eval(inView("#$it")) != true }

    private companion object {
        val BUTTONS = listOf("step_back", "step_into", "step_over", "step_out", "continue", "edit")

        /** The JavaScript condition that the user sees the middle of the element of the [selector]: no other element covers it. */
        fun inView(selector: String) = "(e => { const r = e.getBoundingClientRect(); " +
            "return r.height > 0 && e.contains(document.elementFromPoint(r.x + r.width / 2, r.y + r.height / 2)) })(document.querySelector('$selector'))"
    }
}
