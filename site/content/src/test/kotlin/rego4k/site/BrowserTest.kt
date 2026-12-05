package rego4k.site

import com.sun.net.httpserver.SimpleFileServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import rego4k.debugger.browser.Browser
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files

/**
 * Each page of the site in a headless browser (see [Browser]), at each width of [WIDTHS] and in each colour scheme:
 * the page does not scroll sideways, no element goes past the right edge, each image loads, and the console has no
 * messages. These are the checks of the skill `create-website` (`references/quality.md`, "Checks").
 *
 * If the system property `rego4k.site.shots` names a directory, the test also saves a screenshot of the full page into
 * it, as `<page>-<width>-<scheme>.png`. The task `shots` sets it.
 */
class BrowserTest {
    private val output = Files.createTempDirectory("site").toFile().also { Site(File(".")).write(it, PlaceholderScreenshots.directory) }
    private val server = SimpleFileServer.createFileServer(InetSocketAddress("localhost", 0), output.toPath(), SimpleFileServer.OutputLevel.NONE).apply { start() }
    private val shots = System.getProperty("rego4k.site.shots")?.let(::File)

    @AfterEach
    fun stop() = server.stop(0)

    @Test
    fun `each page fits each width in each colour scheme, and loads its images`(@TempDir storage: File) {
        val browser = Browser(storage)
        val pages = output.walkTopDown().filter { it.name == "index.html" }.map { "/" + it.parentFile.relativeTo(output).invariantSeparatorsPath }.map { if (it == "/") it else "$it/" }.sorted().toList()
        val failures = pages.flatMap { page ->
            WIDTHS.flatMap { width ->
                SCHEMES.flatMap { scheme ->
                    browser.resize(width, HEIGHT)
                    browser.load("http://localhost:${server.address.port}$page")
                    browser.eval("document.documentElement.dataset.theme = '$scheme'")
                    val fails = browser.layoutFailures() + console(browser)
                    shots?.let { browser.pageScreenshot(it.resolve("${name(page)}-$width-$scheme.png")) }
                    fails.map { "$page at $width px, $scheme: $it" }
                }
            }
        }
        assertEquals(emptyList<String>(), failures)
    }

    /**
     * The hero says what rego4k is and what to do next in the first screen of a laptop: its main button is above the
     * fold. The height of the headline depends on its font, so the test runs only when the fonts of Fontshare load.
     */
    @Test
    fun `the main call to action of the home page is in the first screen at 1440 x 900`(@TempDir storage: File) {
        val browser = Browser(storage)
        browser.resize(1440, HEIGHT)
        browser.load("http://localhost:${server.address.port}/")
        browser.eval("document.fonts.ready.then(() => window.fontsReady = true)")
        browser.waitUntil("window.fontsReady")
        val loaded = "[...document.fonts].some((f) => f.family.replaceAll('\"', '') === 'Cabinet Grotesk' && f.status === 'loaded')"
        assumeTrue(browser.eval(loaded) == true, "the fonts of Fontshare did not load")
        assertTrue(browser.text("document.querySelector('.hero .btn-primary').getBoundingClientRect().bottom").toDouble() <= HEIGHT)
    }

    /**
     * A screenshot has an image for each theme, and the page shows only the image of its theme. A click on the theme
     * switch changes the image at once, with no reload.
     */
    @Test
    fun `a screenshot shows the image of the theme`(@TempDir storage: File) {
        val browser = Browser(storage)
        browser.resize(1440, HEIGHT)
        val visible = "[...document.querySelectorAll('.screenshot img')].filter((img) => img.offsetWidth > 0).map((img) => img.className).join(' ')"
        for (page in listOf("/", "/guides/debugger/", "/docs/debugger/")) {
            browser.open("http://localhost:${server.address.port}$page")
            for (scheme in SCHEMES) {
                browser.eval("document.documentElement.dataset.theme = '$scheme'")
                assertEquals(scheme, browser.text(visible), "$page, $scheme")
            }
            // The switch follows a theme that another script sets, after the browser delivers the change of the attribute.
            browser.waitUntil("document.querySelector('.theme-switch').getAttribute('aria-pressed') === 'true'")
            browser.eval("document.querySelector('.theme-switch').click()")
            assertEquals("light", browser.text(visible), "$page, after a click on the switch")
        }
    }

    /**
     * The theme switch in the navigation: a click changes the theme of the page and the state of the button, and the
     * next page that the reader opens has the same theme. A second click goes back.
     */
    @Test
    fun `the theme switch changes the theme, and the next page keeps it`(@TempDir storage: File) {
        val browser = Browser(storage)
        browser.resize(390, HEIGHT)
        browser.open("http://localhost:${server.address.port}/")
        val first = browser.text("getComputedStyle(document.body).backgroundColor")
        val wasDark = browser.text("document.querySelector('.theme-switch').getAttribute('aria-pressed')") == "true"
        browser.eval("document.querySelector('.theme-switch').click()")
        val theme = if (wasDark) "light" else "dark"
        assertEquals(theme, browser.text("document.documentElement.dataset.theme"))
        assertEquals((!wasDark).toString(), browser.text("document.querySelector('.theme-switch').getAttribute('aria-pressed')"))
        assertTrue(browser.text("getComputedStyle(document.body).backgroundColor") != first)

        browser.open("http://localhost:${server.address.port}/docs/")
        assertEquals(theme, browser.text("document.documentElement.dataset.theme"))
        assertEquals(theme, browser.text("localStorage.getItem('rego4k-theme')"))
        assertEquals((!wasDark).toString(), browser.text("document.querySelector('.theme-switch').getAttribute('aria-pressed')"))
        browser.eval("document.querySelector('.theme-switch').click()")
        assertEquals(wasDark.toString(), browser.text("document.querySelector('.theme-switch').getAttribute('aria-pressed')"))
        assertEquals(first, browser.text("getComputedStyle(document.body).backgroundColor"))
        assertEquals(emptyList<String>(), console(browser))
    }

    /** The screenshot of the debugger is below the title of its band, and a click enlarges it over the page. */
    @Test
    fun `a click on the screenshot of the debugger enlarges it, and a second click closes it`(@TempDir storage: File) {
        val browser = Browser(storage)
        for (width in listOf(1440, 390)) {
            browser.resize(width, HEIGHT)
            browser.open("http://localhost:${server.address.port}/")
            assertEquals("H3,FIGURE,DIV", browser.text("Array.from(document.getElementById('debugger').children).map(e => e.tagName).join()"))
            fun shown() = browser.text("Array.from(document.querySelectorAll('.zoom img')).filter(e => e.offsetWidth >= 1400).length")
            assertEquals("0", shown())
            browser.eval("document.querySelector('.zoom-in').click()")
            browser.waitUntil("document.getElementById('debugger-zoom').open")
            assertEquals("1", shown())
            browser.eval("document.querySelector('.zoom img').click()")
            browser.waitUntil("!document.getElementById('debugger-zoom').open")
            assertEquals("0", shown())
        }
        assertEquals(emptyList<String>(), console(browser))
    }

    /** The reader of the home page sees each line of code on a laptop: no block of code has a scrollbar. */
    @Test
    fun `no code of the home page scrolls at 1280 px`(@TempDir storage: File) {
        val browser = Browser(storage)
        browser.resize(1280, HEIGHT)
        browser.open("http://localhost:${server.address.port}/")
        assertEquals("", browser.text("Array.from(document.querySelectorAll('.code pre')).filter(e => e.scrollWidth > e.clientWidth).map(e => e.closest('.code').querySelector('figcaption').textContent + ': ' + e.scrollWidth + ' > ' + e.clientWidth).join()"))
    }

    /** The files of the tree shaking band: first with the deleted lines marked, and without them after a click on After. */
    @Test
    fun `the switch of the tree shaking band hides the deleted lines, and shows them again`(@TempDir storage: File) {
        val browser = Browser(storage)
        browser.resize(1440, HEIGHT)
        browser.open("http://localhost:${server.address.port}/")
        fun lines() = browser.text("Array.from(document.querySelectorAll('.shake-files .line')).filter(e => e.offsetHeight > 0 && e.textContent.trim()).map(e => e.textContent.split(/[ (]/)[0] + (e.classList.contains('deleted') ? ' deleted' : '')).join()")
        fun pressed() = browser.text("document.querySelector('.shake-files [aria-pressed=true]').textContent")
        fun click(label: String) = browser.eval("Array.from(document.querySelectorAll('.shake-files button')).find(e => e.textContent.startsWith('$label')).click()")
        val before = "package,import,allow,audit deleted,package,is_admin,can_audit deleted"
        assertEquals(listOf(before, "Before"), listOf(lines(), pressed()))
        assertEquals("true", browser.text("Array.from(document.querySelectorAll('.shake-files pre')).every(e => e.scrollWidth <= e.clientWidth)"))
        click("After")
        browser.waitUntil("document.querySelector('.shake-files').classList.contains('shaken')")
        assertEquals(listOf("package,import,allow,package,is_admin", "After the shake for authz/allow"), listOf(lines(), pressed()))
        click("Before")
        browser.waitUntil("!document.querySelector('.shake-files').classList.contains('shaken')")
        assertEquals(listOf(before, "Before"), listOf(lines(), pressed()))
        assertEquals(emptyList<String>(), console(browser))
    }

    /**
     * Loads the page at [url], and waits until the web component `<theme-switch>` runs: Rocket removes `data-ignore`
     * from it when Datastar has applied the attributes of its button.
     */
    private fun Browser.open(url: String) {
        load(url)
        waitUntil("(e => e.hasAttribute('data-rocket-host') && !e.hasAttribute('data-ignore'))(document.querySelector('theme-switch'))")
    }

    /**
     * The messages of the console. A message about Fontshare does not count: the tests can run where a firewall blocks
     * Fontshare, and the page then shows the fallback fonts of the tokens.
     */
    private fun console(browser: Browser) = browser.console().split('\n').filter { it.isNotEmpty() && "fontshare.com" !in it }

    /** The name of the screenshots of a [page]: `home` for `/`, and `guides-library` for `/guides/library/`. */
    private fun name(page: String) = page.trim('/').replace('/', '-').ifEmpty { "home" }

    private companion object {
        val WIDTHS = listOf(390, 768, 1440)
        val SCHEMES = listOf("light", "dark")
        const val HEIGHT = 900
    }
}
