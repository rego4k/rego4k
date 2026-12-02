package rego4k.debugger.pages

import org.http4k.server.Http4kServer
import org.http4k.server.SunHttp
import org.http4k.server.asServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.debugger.server.Debugger
import rego4k.encodings.JsonWriter
import rego4k.stdlib.stdlib
import rego4k.values.Str
import java.io.File

/**
 * The page in a real browser engine (see [Browser]), with the real server on a free port. `DatastarWebDriver` tests
 * the page itself (see [PageTest]). This test examines only what that driver cannot: the browser loads the Datastar
 * client of the server as an ES module, Datastar reads the streamed responses of `fetch`, the keys start the
 * commands, and a change of a text patches its colours after the debounce. It also makes the screenshot of the README.
 */
class BrowserTest {
    private lateinit var server: Http4kServer
    private lateinit var browser: Browser

    @BeforeEach
    fun start(@TempDir storage: File) {
        server = Debugger(Rego(Builtins.stdlib, cache = RegoCache())).asServer(SunHttp(0)).start()
        browser = Browser(storage)
        browser.load("http://localhost:${server.port()}/")
        // Datastar runs as a module after the load. It is ready when it has bound the query field to its signal.
        browser.waitUntil("document.getElementById('query').value === 'data.app'")
    }

    @AfterEach
    fun stop() {
        assertEquals("", browser.errors())
        server.stop()
    }

    @Test
    fun `Datastar runs the page, and the keys step through the example`() {
        key("Enter", ctrl = true)
        assertEquals("Paused at step 1: Enter query", status())
        key("F11")
        assertTrue(status().startsWith("Paused at step 2: Enter expr")) { status() }
        key("F10")
        key("F11", shift = true)
        key("F8")
        assertTrue(status().startsWith("Done after")) { status() }
    }

    @Test
    fun `a change of the text in an editor patches its colours after the debounce`() {
        browser.eval(
            """
            const editor = document.getElementById('editor');
            editor.value = editor.value + '\n# a new comment\n';
            editor.dispatchEvent(new Event('input', {bubbles: true}));
            """,
        )
        browser.waitUntil("[...document.querySelectorAll('#colours-editor .tok-comment')].some((c) => c.textContent === '# a new comment')")
        assertTrue(browser.text("document.getElementById('editor').value").endsWith("# a new comment\n"))
    }

    @Test
    fun `a screenshot of the example at a breakpoint`() {
        key("Enter", ctrl = true)
        click("[...document.querySelectorAll('#explorer .file')].find((f) => f.textContent === 'policy.rego')")
        click("document.querySelectorAll('#code .number')[11]")
        key("F8")
        key("F11")
        key("F11")
        assertEquals("item[\"price\"] = input[\"items\"][0][\"price\"]", browser.text("document.getElementById('read').textContent"))
        browser.screenshot(File("build/screenshots/debugger.png"))
        assertTrue(File("build/screenshots/debugger.png").length() > 0)
    }

    /** Clicks the element of the JavaScript [element], and waits until the page changes. */
    private fun click(element: String) = changing { browser.eval("$element.click()") }

    /** Presses the [key] in the page, and waits until the page changes. */
    private fun key(key: String, shift: Boolean = false, ctrl: Boolean = false) = changing {
        browser.eval("document.dispatchEvent(new KeyboardEvent('keydown', {key: '$key', shiftKey: $shift, ctrlKey: $ctrl, bubbles: true}))")
    }

    /** Does [action], and waits until the HTML of the page changes. */
    private fun changing(action: () -> Unit) {
        val before = browser.text("document.getElementById('debugger').outerHTML")
        action()
        browser.waitUntil("document.getElementById('debugger').outerHTML !== ${js(before)}")
    }

    private fun status() = browser.text("document.getElementById('status').textContent")
}

/** The JavaScript string literal of [text]. */
private fun js(text: String) = JsonWriter.write(Str(text)).toString()
