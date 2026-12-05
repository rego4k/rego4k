package rego4k.debugger.pages

import org.http4k.core.Filter
import org.http4k.core.NoOp
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.SERVICE_UNAVAILABLE
import org.http4k.core.then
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
import rego4k.debugger.browser.Browser
import rego4k.debugger.scripts.RequestFailure
import rego4k.debugger.server.Debugger
import rego4k.encodings.JsonWriter
import rego4k.stdlib.stdlib
import rego4k.values.Str
import java.io.File
import rego4k.re2.Re2Engine

/**
 * The page in a real browser engine (see [Browser]), with the real server on a free port. `DatastarWebDriver` tests
 * the page itself (see [PageTest]). This test examines only what that driver cannot: the browser loads the Datastar
 * client of the server as an ES module, Datastar reads the streamed responses of `fetch`, the keys start the
 * commands, and a change of a text patches its colours after the debounce. It also makes the screenshot of the README.
 */
class BrowserTest {
    private lateinit var server: Http4kServer
    private lateinit var browser: Browser

    /** Changes each request before the debugger gets it, or rejects it. */
    private var front: Filter = Filter.NoOp

    @BeforeEach
    fun start(@TempDir storage: File) {
        val debugger = Debugger(Rego(Builtins.Pure.stdlib(Re2Engine), cache = RegoCache()))
        // The debugger at `/`, and below the path `/debugger/`, as an application mounts it.
        val mounted = { request: Request ->
            if (request.uri.path.startsWith("/debugger/")) debugger(request.uri(request.uri.path(request.uri.path.removePrefix("/debugger")))) else debugger(request)
        }
        server = { request: Request -> front.then(mounted)(request) }.asServer(SunHttp(0)).start()
        browser = Browser(storage)
        load("/")
    }

    /**
     * Loads the page at [path], and waits until Datastar runs it. Datastar applies the attributes of the page in a
     * timer after its script runs. Before that time, the page ignores the keys and the changes of the text. Thus the
     * function adds a probe element with a `data-init` attribute, and waits until Datastar runs it.
     */
    private fun load(path: String) {
        browser.load("http://localhost:${server.port()}$path")
        browser.eval("const probe = document.createElement('div'); probe.id = 'datastar-probe'; probe.hidden = true; probe.setAttribute('data-init', \"el.dataset.started = 'true'\"); document.body.append(probe)")
        browser.waitUntil("document.getElementById('datastar-probe').dataset.started === 'true'")
    }

    @AfterEach
    fun stop() {
        assertEquals("", browser.errors())
        server.stop()
    }

    @Test
    fun `Datastar runs the page, and the keys step through the example`() {
        key("Enter", ctrl = true)
        assertEquals("Paused at step 5: Enter data.app.allow", status())
        key("F11")
        assertTrue(status().startsWith("Paused at step 6:")) { status() }
        key("F11", shift = true)
        assertTrue(status().endsWith("Exit data.app.allow early")) { status() }
        key("F10")
        assertTrue(status().endsWith("Redo data.app.allow")) { status() }
        key("F8")
        assertTrue(status().startsWith("Done after")) { status() }
    }

    @Test
    fun `a key colours the text in the browser at once, and the marks of the parse errors come after the debounce`() {
        // A module of 200 lines. The browser colours it again at each key.
        val module = "package app\n\n" + (1..66).joinToString("") { i -> "# rule $i\nallow if input.user.roles[_] == \"r$i\"\n\n" }
        browser.eval("const editor = document.getElementById('editor'); editor.value = ${js(module)}; editor.dispatchEvent(new Event('input', {bubbles: true}));")
        val times = (1..20).map {
            browser.eval(
                """
                (() => {
                    const editor = document.getElementById('editor');
                    const start = performance.now();
                    editor.value = editor.value + 'x';
                    editor.dispatchEvent(new Event('input', {bubbles: true}));
                    return performance.now() - start;
                })()
                """,
            ).toString().toDouble()
        }.sorted()
        println("A key to the new colours of a module of 200 lines: the median of 20 keys is ${times[10]} ms, the maximum ${times.last()} ms")
        // 200 lines, and the empty text after the last newline.
        assertEquals(201, browser.text("document.getElementById('editor').value.split('\\n').length").toInt())
        // The last line is a var of 20 x. It does not parse, so the mark of the error can come after it.
        assertEquals("xxxxxxxxxxxxxxxxxxxx", browser.text("[...document.querySelectorAll('#colours-editor .tok-var')].pop().textContent"))
        assertEquals("66", browser.text("document.querySelectorAll('#colours-editor .tok-comment').length"))

        // The module does not parse. The server gives the error, and its mark shows after the debounce.
        browser.eval("const e = document.getElementById('editor'); e.value = 'package app\\nallow if {'; e.dispatchEvent(new Event('input', {bubbles: true}));")
        assertEquals("0", browser.text("document.querySelectorAll('#colours-editor .tok-error').length"))
        browser.waitUntil("document.querySelectorAll('#colours-editor .tok-error').length === 1")
        assertTrue(browser.text("document.getElementById('errors-editor').textContent").contains("rego_parse_error"))
    }

    @Test
    fun `each editor is the web component rego-editor, for Rego and for JSON, and its coloured text scrolls with its text`() {
        assertEquals("query editor input", browser.text("[...document.querySelectorAll('rego-editor')].map((e) => e.querySelector('textarea').id).join(' ')"))
        assertEquals("true", browser.text("customElements.get('rego-editor') !== undefined && document.querySelector('rego-editor').hasAttribute('data-rocket-host')"))
        browser.eval("const input = document.getElementById('input'); input.value = ${js("{\"a\": [1, true]}")}; input.dispatchEvent(new Event('input', {bubbles: true}));")
        assertEquals("\"a\" 1 true", browser.text("['tok-string', 'tok-number', 'tok-keyword'].map((c) => document.querySelector('#colours-input .' + c).textContent).join(' ')"))
        val module = "package app\n" + "# line\n".repeat(300)
        browser.eval("const e = document.getElementById('editor'); e.value = ${js(module)}; e.dispatchEvent(new Event('input', {bubbles: true})); e.scrollTop = 400; e.dispatchEvent(new Event('scroll'));")
        browser.waitUntil("document.getElementById('editor').scrollTop > 0 && document.getElementById('colours-editor').scrollTop === document.getElementById('editor').scrollTop")
        assertEquals("", browser.console())
    }

    @Test
    fun `on focus the editor keeps its left padding, so the colours do not jam against the left edge`() {
        // A line wider than the editor, so the editor can scroll sideways.
        val module = "package app\n\nallow if input.user.roles[_] == \"a_very_long_role_name_that_is_wider_than_the_editor_box_for_sure_xxxxxx\"\n"
        browser.eval("{ const e = document.getElementById('editor'); e.value = ${js(module)}; e.dispatchEvent(new Event('input', {bubbles: true})); }")
        // Scroll the editor right, then focus with the caret at the start. Without scroll-padding, the browser scrolls
        // the left padding out of view (scrollLeft becomes the padding), so the text and the colours jam against the edge.
        browser.eval("{ const e = document.getElementById('editor'); e.focus(); e.setSelectionRange(60, 60); e.scrollLeft = 160; e.blur(); e.setSelectionRange(0, 0); e.focus(); }")
        browser.waitUntil("document.getElementById('editor').scrollLeft === 0 && document.getElementById('colours-editor').scrollLeft === 0")
        // A caret at the end of the long line still scrolls the editor right, and the colours follow it.
        browser.eval("{ const e = document.getElementById('editor'); e.setSelectionRange(${module.length - 3}, ${module.length - 3}); e.blur(); e.focus(); }")
        browser.waitUntil("document.getElementById('editor').scrollLeft > 0 && document.getElementById('colours-editor').scrollLeft === document.getElementById('editor').scrollLeft")
        assertEquals("", browser.console())
    }

    @Test
    fun `the web component scroll-into-view scrolls the box around its parent, and the current line of the trace is in view`() {
        browser.eval(
            """
            const box = document.createElement('div');
            box.id = 'scroll-box';
            box.style.cssText = 'height: 100px; overflow-y: auto';
            box.innerHTML = Array.from({length: 100}, (_, i) => '<div style="height: 20px">' + i + (i === 80 ? '<scroll-into-view hidden></scroll-into-view>' : '') + '</div>').join('');
            document.body.append(box);
            """,
        )
        browser.waitUntil("document.getElementById('scroll-box').scrollTop > 1400")
        assertTrue(browser.text("document.querySelector('#scroll-box scroll-into-view').hasAttribute('data-rocket-host')").toBoolean())
        key("Enter", ctrl = true)
        repeat(30) { key("F11") }
        browser.waitUntil(
            "(() => { const line = document.querySelector('#trace .current'), box = document.getElementById('trace').getBoundingClientRect(), r = line.getBoundingClientRect(); " +
                "return line.querySelector('scroll-into-view') && r.top >= box.top - 1 && r.bottom <= box.bottom + 1 })()",
        )
    }

    @Test
    fun `if the server rejects the request of Debug or does not answer, the page shows why, and the next request hides it`() {
        fun debug() = browser.eval("document.getElementById('start').click()")
        fun awaitFailure(text: String) = browser.waitUntil("[...document.querySelectorAll('request-failure p')].filter(p => p.offsetHeight > 0).map(p => p.textContent).join() === ${js(text)}")
        awaitFailure("")
        front = Filter { { Response(SERVICE_UNAVAILABLE) } }
        debug()
        awaitFailure(RequestFailure.BUSY.message)
        // The signals of a page of another version of the debugger: the server cannot read them.
        front = Filter { next -> { next(it.body("{\"policy\": \"package app\"}")) } }
        debug()
        awaitFailure(RequestFailure.REJECTED.message)
        front = Filter.NoOp
        debug()
        browser.waitUntil("document.querySelector('main.replaying') !== null")
        awaitFailure("")
        server.stop()
        browser.eval("document.getElementById('step_into').click()")
        awaitFailure(RequestFailure.OFFLINE.message)
    }

    @Test
    fun `the page below a path sends its actions to the paths below the path`() {
        load("/debugger/")
        assertTrue(browser.text("[...document.scripts].map((s) => s.src).join(' ')").contains("/debugger/rego-editor.js"))
        key("Enter", ctrl = true)
        assertEquals("Paused at step 5: Enter data.app.allow", status())
        key("F11")
        assertTrue(status().startsWith("Paused at step 6:")) { status() }
    }

    @Test
    fun `a screenshot of the example at a breakpoint`() {
        key("Enter", ctrl = true)
        click("document.querySelectorAll('#code .number')[11]")
        key("F8")
        key("F11")
        key("F11")
        // A response patches the signals, and then the elements. The text of the read comes with the elements.
        val read = "item[\"price\"] = input[\"items\"][0][\"price\"]"
        browser.waitUntil("document.getElementById('read')?.textContent === ${js(read)}")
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
        val before = browser.text(HTML)
        action()
        browser.waitUntil("$HTML !== ${js(before)}")
    }

    /**
     * The HTML of the element `debugger`, without the changes of Rocket. Rocket marks the host of each web component
     * after a patch, and rewrites the actions of its children, so these changes do not show that the server patched
     * the page.
     */
    private val HTML = "document.getElementById('debugger').outerHTML" +
        ".replace(/ data-(rocket-host|scope-children|ignore|rocket-deferred-ignore)(=\"[^\"]*\")?/g, '')" +
        ".replace(/@dispatchRocket\\((&quot;|\")(\\w+)(&quot;|\"),/g, '@$2(')"

    private fun status() = browser.text("document.getElementById('status').textContent")
}

/** The JavaScript string literal of [text]. */
private fun js(text: String) = JsonWriter.write(Str(text)).toString()
