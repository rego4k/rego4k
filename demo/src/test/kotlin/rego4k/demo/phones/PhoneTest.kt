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

    @Test
    fun `the page of the decisions opens with Decide in view and no hint of a key, and scrolls to each decision`() {
        follow("Decisions")
        assertEquals(emptyList<String>(), hidden(listOf("decide")))
        assertEquals("0", browser.text("[...document.querySelectorAll('.key-hint')].filter(e => e.offsetHeight > 0).length"))
        repeat(2) {
            browser.eval("scrollTo(0, 0); document.getElementById('decide').click()")
            browser.waitUntil("scrollY > 0 && ${inView("#decision h2")}")
        }
        browser.eval("scrollTo(0, 0); document.querySelectorAll('#explorer .example')[1].click()")
        browser.waitUntil("document.querySelectorAll('#explorer .example')[1].classList.contains('focused')")
        assertEquals("0", browser.text("scrollY"))
        assertEquals("", browser.errors())
    }

    @Test
    fun `the choice of the kind of decision opens the signed decisions with Decide in view, and Decide scrolls to the signed decision`() {
        follow("Decisions")
        assertEquals(emptyList<String>(), hidden(listOf("kind-choice")))
        browser.open(base, browser.text("[...document.querySelectorAll('#kind-choice a')].find(a => a.textContent === 'Signed').getAttribute('href')"))
        assertEquals(emptyList<String>(), hidden(listOf("kind-choice", "decide")))
        browser.click("decide", "scrollY > 0 && document.getElementById('verify') !== null && ${inView("#decision h2")}")
        browser.click("verify", "document.getElementById('verification-result') !== null")
        assertTrue(browser.text("document.getElementById('verification-result').textContent").startsWith("Valid:"))
        assertEquals("", browser.errors())
    }

    @Test
    fun `the tree shaking page scrolls to the dry run after Shake, and to the file after a click on a file`() {
        follow("Tree shaking")
        assertEquals(emptyList<String>(), hidden(listOf("shake")))
        browser.eval("document.getElementById('shake').click()")
        browser.waitUntil("scrollY > 0 && ${inView("#status")} && ${inView("#explorer .file")}")
        browser.eval("document.querySelector('#explorer .file').click()")
        browser.waitUntil(inView("#file-title"))
        assertEquals("", browser.errors())
    }

    @Test
    fun `the link Debugger opens an example with Debug in view, and Debug stops in its policy`() {
        follow("Debugger")
        assertEquals(emptyList<String>(), hidden(listOf("start")))
        assertEquals("decision := data.httpapi.authz.decision", browser.text("document.getElementById('query').value"))
        browser.click("start", "document.querySelector('main.replaying') !== null")
        browser.waitUntil(inView("#code .line.current .number"))
        assertEquals("", browser.errors())
    }

    /** Opens the page of the [link] in the menu, from the list of the policies. */
    private fun follow(link: String) {
        browser.open(base, "/")
        browser.click("menu-button", inView("#menu a"))
        browser.open(base, browser.text("[...document.querySelectorAll('#menu a')].find(a => a.textContent === '$link').getAttribute('href')"))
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
