package rego4k.demo

import com.sun.net.httpserver.HttpServer
import org.http4k.server.HttpExchangeHandler
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import rego4k.debugger.browser.Browser
import rego4k.demo.directories.DemoDirectory
import rego4k.demo.directories.payments
import rego4k.demo.directories.write
import rego4k.demo.filters.SecurityHeaders
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Path

/**
 * Each page of the demo in a headless browser (see [Browser]), at each width of [WIDTHS] and in each colour scheme:
 * the page does not scroll sideways, no element goes past the right edge, and the console has no messages. The pages
 * of the debugger and of tree shaking show a bundle, so that the code, the editors and the panels have content. The
 * page `files` is the debugger on a bundle of a directory, with the actions on the files.
 *
 * The demo of the test has only the [SecurityHeaders] as its limits, because the browser must apply the
 * `Content-Security-Policy`. The test sends more than 300 requests in 10 s, as no reader does. If the rate limit of the
 * demo rejects the script of a web component with 429, the browser does not run that component. For example,
 * `<theme-switch>` then keeps the marker `data-rocket-deferred-ignore` of Rocket. `ClientRateLimitTest` and
 * `DemoLimitsTest` test the limits.
 *
 * If the system property `rego4k.demo.shots` names a directory, the test also saves a screenshot of each page into it,
 * as `<page>-<width>-<scheme>.png`. The task `shots` sets it.
 */
class BrowserTest {
    private val server = serve(Demo(limits = SecurityHeaders))

    @TempDir
    lateinit var root: Path

    /** The demo on a directory with the bundle `payments`, which the debugger can change. */
    private val writable by lazy {
        root.payments().write("bundles/payments/examples/small.md" to "A **small** payment, below the limit of `data.payments.limit`. The policy allows it.\n")
        serve(Demo(DemoDirectory(root, writable = true), limits = SecurityHeaders))
    }
    private val shots = System.getProperty("rego4k.demo.shots")?.let(::File)

    @AfterEach
    fun stop() {
        server.stop(0)
        writable.stop(0)
    }

    @Test
    fun `each page fits each width in each colour scheme`(@TempDir storage: File) {
        val browser = Browser(storage)
        // The page of the files: the debugger edits a bundle that it can change, with the actions on the files.
        val files = "files" to { browser: Browser, _: String -> browser.open("http://localhost:${writable.address.port}", "/debugger/?bundle=payments") }
        // The description of an example input above its editor, in the debugger of the same bundle.
        val example = "example" to { browser: Browser, _: String ->
            browser.open("http://localhost:${writable.address.port}", "/debugger/?bundle=payments")
            browser.eval("Array.from(document.querySelectorAll('#explorer .file')).find(e => e.textContent.trim() === 'small.input.json').click()")
            browser.waitUntil("document.getElementById('file-description') !== null")
        }
        val failures = (PAGES + files + example).flatMap { (name, show) ->
            WIDTHS.flatMap { width ->
                SCHEMES.flatMap { scheme ->
                    browser.resize(width, HEIGHT)
                    show(browser, "http://localhost:${server.address.port}")
                    browser.eval("document.documentElement.dataset.theme = '$scheme'")
                    val fails = browser.layoutFailures() + console(browser)
                    shots?.let { browser.pageScreenshot(it.resolve("$name-$width-$scheme.png")) }
                    fails.map { "$name at $width px, $scheme: $it" }
                }
            }
        }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun `the control of the theme sets data-theme, keeps the choice after a reload, and System follows the system again`(@TempDir storage: File) {
        val browser = Browser(storage)
        val base = "http://localhost:${server.address.port}"
        browser.open(base, "/")
        // The script in the head sets the theme of the system before the first paint. Monocle prefers the light scheme.
        val system = browser.text("matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'")
        fun theme() = browser.text("document.documentElement.dataset.theme || 'none'")
        fun stored() = browser.text("localStorage.getItem('rego4k-theme') || 'none'")
        fun pressed() = browser.text("Array.from(document.querySelectorAll('[aria-pressed=true]')).map(b => b.id).join()")
        assertEquals(listOf(system, "none", "theme-system"), listOf(theme(), stored(), pressed()))
        browser.eval("document.getElementById('theme-dark').click()")
        assertEquals(listOf("dark", "dark", "theme-dark"), listOf(theme(), stored(), pressed()))
        browser.open(base, "/debugger/")
        assertEquals(listOf("dark", "theme-dark"), listOf(theme(), pressed()))
        browser.eval("document.getElementById('theme-light').click()")
        assertEquals(listOf("light", "light", "theme-light"), listOf(theme(), stored(), pressed()))
        browser.open(base, "/shaking/")
        assertEquals(listOf("light", "theme-light"), listOf(theme(), pressed()))
        browser.eval("document.getElementById('theme-system').click()")
        assertEquals(listOf(system, "none", "theme-system"), listOf(theme(), stored(), pressed()))
        browser.open(base, "/openapi")
        assertEquals(listOf(system, "theme-system"), listOf(theme(), pressed()))
        assertEquals("", browser.console())
    }

    @Test
    fun `on the tree shaking page, Enter adds an entrypoint, a chip removes one, and Shake shakes for all of them`(@TempDir storage: File) {
        val browser = Browser(storage)
        browser.open("http://localhost:${server.address.port}", "/shaking/")
        val chips = "Array.from(document.querySelectorAll('#entrypoints .chip .name')).map(e => e.textContent).join()"
        assertEquals("api/authz/decision,deployments/approval/decision", browser.text(chips))
        browser.eval("const e = document.getElementById('entrypoint'); e.value = 'billing/refunds/decision'; e.dispatchEvent(new Event('input', {bubbles: true}));")
        browser.eval("document.getElementById('entrypoint').dispatchEvent(new KeyboardEvent('keydown', {key: 'Enter', bubbles: true}))")
        browser.waitUntil("document.querySelectorAll('#entrypoints .chip').length === 3")
        assertEquals("", browser.text("document.getElementById('entrypoint').value"))
        browser.eval("document.getElementById('remove-0').click()")
        browser.waitUntil("document.querySelectorAll('#entrypoints .chip').length === 2")
        assertEquals("deployments/approval/decision,billing/refunds/decision", browser.text(chips))
        browser.eval("document.getElementById('shake').click()")
        browser.waitUntil("document.getElementById('status').textContent.startsWith('Tree shaking for deployments/approval/decision, billing/refunds/decision keeps')")
        assertEquals("", browser.console())
    }

    @Test
    fun `the choice of a bundle on the page of the decisions opens the decisions of that bundle`(@TempDir storage: File) {
        val browser = Browser(storage)
        browser.open("http://localhost:${server.address.port}", "/decisions")
        assertEquals("/policies/default/decisions", browser.text("location.pathname"))
        browser.eval("document.querySelector('#bundle-choice summary').click()")
        assertEquals("true", browser.text("document.getElementById('bundle-choice').open"))
        browser.eval("document.getElementById('bundle-kubernetes').click()")
        browser.waitUntil("location.pathname === '/policies/kubernetes/decisions' && document.getElementById('example-description') !== null")
        assertEquals("Example: compliant-pod", browser.text("document.getElementById('example-description').textContent"))
    }

    @Test
    fun `the coloured text of the editor, the code view and the panels follow the chosen theme`(@TempDir storage: File) {
        val browser = Browser(storage)
        browser.open("http://localhost:${server.address.port}", "/debugger/")
        val selectors = listOf(".text-editor", ".text-editor .tok-keyword", ".explorer", "#tools")
        val colours = listOf("light", "dark").map { theme ->
            browser.eval("document.getElementById('theme-$theme').click()")
            selectors.map { selector -> browser.text("(e => { const s = getComputedStyle(e); return s.backgroundColor + ' ' + s.color })(document.querySelector('$selector'))") }
        }
        selectors.forEachIndexed { i, selector -> assertTrue(colours[0][i] != colours[1][i]) { "$selector: ${colours[0][i]}" } }
    }

    @Test
    fun `the tokens of the demo replace the default tokens of the modules, in each theme`(@TempDir storage: File) {
        val browser = Browser(storage)
        browser.open("http://localhost:${server.address.port}", "/debugger/")
        val values = SCHEMES.associateWith { scheme ->
            browser.eval("document.documentElement.dataset.theme = '$scheme'")
            listOf("--panel" to "--color-surface", "--accent" to "--color-accent").map { (module, site) ->
                browser.text("getComputedStyle(document.documentElement).getPropertyValue('$module').trim()") to
                    browser.text("getComputedStyle(document.documentElement).getPropertyValue('$site').trim()")
            }
        }
        for ((scheme, pairs) in values) for ((module, site) in pairs) assertEquals(site, module) { scheme }
        assertTrue(values.getValue("light") != values.getValue("dark")) { values.toString() }
    }

    /**
     * The messages of the console. A message about Fontshare does not count: the tests can run where a firewall blocks
     * Fontshare, and the page then shows the fallback fonts of the tokens.
     */
    private fun console(browser: Browser) = browser.console().split('\n').filter { it.isNotEmpty() && "fontshare.com" !in it }

    private companion object {
        /** A server of the [demo] on a free port. */
        fun serve(demo: Demo): HttpServer = HttpServer.create(InetSocketAddress("localhost", 0), 0).apply {
            createContext("/", HttpExchangeHandler(demo))
            start()
        }

        val WIDTHS = listOf(390, 1440)
        val SCHEMES = listOf("light", "dark")
        const val HEIGHT = 900

        /** Loads the page at the [path] of the demo at [base], and waits until Datastar runs it. */
        fun Browser.open(base: String, path: String) {
            load(base + path)
            eval("const probe = document.createElement('div'); probe.hidden = true; probe.setAttribute('data-init', \"el.dataset.started = 'true'\"); probe.id = 'datastar-probe'; document.body.append(probe)")
            waitUntil("document.getElementById('datastar-probe').dataset.started === 'true'")
            // Rocket removes `data-ignore` from the control of the theme when Datastar has applied its buttons.
            try {
                waitUntil("(e => e.hasAttribute('data-rocket-host') && !e.hasAttribute('data-ignore'))(document.getElementById('theme-choice'))")
            } catch (e: IllegalStateException) {
                throw IllegalStateException("the control of the theme did not start on $path: " + text("document.getElementById('theme-choice').outerHTML"), e)
            }
        }

        /** Clicks the element with the [id], and waits until the JavaScript [condition] is true. */
        fun Browser.click(id: String, condition: String) {
            eval("document.getElementById('$id').click()")
            waitUntil(condition)
        }

        /** The name of each page, and how to show it in a browser, from the URL of the demo. */
        val PAGES: List<Pair<String, (Browser, String) -> Unit>> = listOf(
            "policies" to { browser, base -> browser.open(base, "/") },
            "policy" to { browser, base -> browser.open(base, "/policies/kubernetes") },
            "decisions" to { browser, base ->
                browser.open(base, "/policies/default/decisions?example=carol-deletes-a-user")
                browser.click("decide", "document.querySelectorAll('#decision pre').length > 0")
            },
            "verification" to { browser, base ->
                browser.open(base, "/policies/default/decisions?example=carol-deletes-a-user")
                browser.click("decide", "document.getElementById('verify') !== null")
                browser.click("verify", "document.getElementById('cosign-command') !== null")
                browser.eval("document.getElementById('verification').scrollIntoView()")
            },
            "pure" to { browser, base ->
                browser.open(base, "/policies/expenses/decisions?example=self-approval")
                browser.eval("document.getElementById('pure').click()")
                browser.click("decide", "document.getElementById('pure-error') !== null")
                browser.eval("document.getElementById('pure-error').scrollIntoView()")
            },
            "debugger" to { browser, base ->
                browser.open(base, "/policies/documents")
                browser.open(base, browser.text("document.getElementById('open-debugger').getAttribute('href')"))
                browser.click("start", "document.getElementById('status').textContent.startsWith('Paused')")
                // The first steps are in the query. Step until the code view shows the module of the policy.
                while (browser.eval("document.querySelectorAll('#code .line').length > 1") != true) {
                    browser.eval("window.testStatus = document.getElementById('status').textContent")
                    browser.click("step_into", "document.getElementById('status').textContent !== window.testStatus")
                }
            },
            "tests" to { browser, base ->
                browser.open(base, "/policies/default")
                browser.open(base, browser.text("document.getElementById('open-debugger').getAttribute('href')"))
                browser.click("tool-test", "document.getElementById('tests') !== null")
                browser.eval("document.getElementById('tools').scrollIntoView()")
            },
            "parse" to { browser, base ->
                browser.open(base, "/policies/kubernetes")
                browser.open(base, browser.text("document.getElementById('open-debugger').getAttribute('href')"))
                browser.click("tool-parse", "document.getElementById('tool-text') !== null")
                browser.eval("document.getElementById('tools').scrollIntoView()")
            },
            "explain" to { browser, base ->
                browser.open(base, "/policies/default")
                browser.open(base, browser.text("document.getElementById('open-debugger').getAttribute('href')"))
                browser.click("tool-explain", "document.getElementById('tool-text') !== null")
                browser.eval("document.getElementById('tools').scrollIntoView()")
            },
            "shaking" to { browser, base -> browser.open(base, "/shaking/") },
            "openapi" to { browser, base -> browser.load("$base/openapi") },
        )
    }
}
