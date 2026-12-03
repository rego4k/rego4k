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
    private val output = Files.createTempDirectory("site").toFile().also { Site(File(".")).write(it) }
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
                    val fails = browser.text(FAILS).split('\n').filter { it.isNotEmpty() } + console(browser)
                    shots?.let { screenshot(browser, width, it.resolve("${name(page)}-$width-$scheme.png")) }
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
     * The messages of the console. A message about Fontshare does not count: the tests can run where a firewall blocks
     * Fontshare, and the page then shows the fallback fonts of the tokens.
     */
    private fun console(browser: Browser) = browser.console().split('\n').filter { it.isNotEmpty() && "fontshare.com" !in it }

    /** Makes the window as tall as the page, and saves an image of it in [file]. */
    private fun screenshot(browser: Browser, width: Int, file: File) {
        browser.resize(width, browser.text("document.documentElement.scrollHeight").toDouble().toInt())
        browser.screenshot(file)
    }

    /** The name of the screenshots of a [page]: `home` for `/`, and `guides-library` for `/guides/library/`. */
    private fun name(page: String) = page.trim('/').replace('/', '-').ifEmpty { "home" }

    private companion object {
        val WIDTHS = listOf(390, 768, 1440)
        val SCHEMES = listOf("light", "dark")
        const val HEIGHT = 900

        /**
         * The script of `references/quality.md`: each failure of the page, one on each line. An element in a box that
         * scrolls sideways (a block of code or a table) does not count: the reader scrolls the box, not the page. The
         * script examines the box itself.
         */
        const val FAILS = """(() => {
            const fails = [];
            const scrolls = el => ['auto', 'scroll'].includes(getComputedStyle(el).overflowX);
            const inScrollingBox = el => { for (let p = el.parentElement; p; p = p.parentElement) if (scrolls(p)) return true; return false; };
            if (document.documentElement.scrollWidth > innerWidth) fails.push('page scrolls sideways');
            document.querySelectorAll('body *').forEach(el => {
                const r = el.getBoundingClientRect();
                if (r.width && r.right > innerWidth + 1 && !inScrollingBox(el)) fails.push(`overflows: ${'$'}{el.tagName.toLowerCase()}.${'$'}{el.className}`);
            });
            document.querySelectorAll('img').forEach(img => {
                if (!img.complete || !img.naturalWidth) fails.push(`broken image: ${'$'}{img.src}`);
            });
            return fails.slice(0, 20).join('\n');
        })()"""
    }
}
