package rego4k.debugger.browser

import com.sun.javafx.webkit.WebConsoleListener
import javafx.application.Platform
import javafx.concurrent.Worker
import javafx.scene.Scene
import javafx.scene.web.WebView
import javafx.stage.Stage
import java.awt.image.BufferedImage
import java.io.File
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

/**
 * A headless browser for the tests of the page: the WebKit engine of JavaFX ([WebView]) on Monocle, the headless
 * platform of JavaFX. It needs no display and no browser on the machine. Its JavaScript engine has the features of
 * Safari 18, for example `fetch`, `async` functions and `structuredClone`.
 *
 * Each browser has its own [storage] directory, so the local storage of one test does not change another test. The
 * window is 1400 x 900 px, until [resize] changes it.
 *
 * ```
 * val browser = Browser(storage)
 * browser.load("http://localhost:8181/")
 * browser.eval("document.getElementById('start').click()")   // Datastar posts the start
 * browser.waitUntil("document.getElementById('status').textContent.startsWith('Paused')")
 * ```
 */
class Browser(storage: File) {
    private val stage: Stage = onPage { Stage().apply { scene = Scene(WebView(), WIDTH, HEIGHT) }.also { it.show() } }
    private val view = stage.scene.root as WebView
    private val console = ConcurrentLinkedQueue<String>()

    init {
        onPage {
            view.engine.userDataDirectory = storage
            consoles[view] = console
        }
    }

    /**
     * Changes the size of the window, and thus of the viewport of the page, to [width] x [height] px. It waits until the
     * page has the new size, and two frames more, so that the browser has drawn the page at that size. The window can be
     * as tall as [MAX_HEIGHT] px.
     */
    fun resize(width: Int, height: Int) {
        require(height <= MAX_HEIGHT) { "the window can be $MAX_HEIGHT px tall, not $height px" }
        onPage {
            stage.width = width.toDouble()
            stage.height = height.toDouble()
        }
        waitUntil("innerWidth === $width && innerHeight === $height")
        eval("window.testDrawn = false; requestAnimationFrame(() => requestAnimationFrame(() => window.testDrawn = true))")
        waitUntil("window.testDrawn")
    }

    /**
     * Loads the page at [url], and waits until the page and its scripts are loaded. It fails if the load fails.
     *
     * The load worker of JavaFX succeeds when the parser is at the end of the HTML (`document.readyState` is
     * `interactive`). At that time, the browser has not run the module scripts. Thus the function also waits until
     * `document.readyState` is `complete`, after the browser ran all the scripts of the page.
     *
     * On a machine with a high load, WebKit sometimes fails a load with no exception, for example a page with large
     * images. Then the function loads the page again, at most [LOAD_ATTEMPTS] times. A page that does not load fails
     * each time.
     */
    fun load(url: String) {
        repeat(LOAD_ATTEMPTS - 1) { if (tryLoad(url)) return }
        check(tryLoad(url)) { "the load of $url failed: ${onPage { view.engine.loadWorker.exception }}" }
    }

    /** Loads the page at [url] one time, as [load] does. It gives false if the load failed. */
    private fun tryLoad(url: String): Boolean {
        val loaded = CountDownLatch(1)
        var state: Worker.State? = null
        onPage {
            view.engine.loadWorker.stateProperty().addListener { _, _, next ->
                state = next
                if (next == Worker.State.SUCCEEDED || next == Worker.State.FAILED) loaded.countDown()
            }
            console.clear()
            view.engine.load(url)
        }
        check(loaded.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) { "the page $url did not load" }
        if (state != Worker.State.SUCCEEDED) return false
        waitUntil("document.readyState === 'complete'")
        // The errors of the scripts of the page, for [errors].
        eval("window.testErrors = []; window.addEventListener('error', (e) => testErrors.push(e.message))")
        return true
    }

    /** The value of the JavaScript [script] in the page: a String, a Number, a Boolean, null, or a JavaScript object. */
    fun eval(script: String): Any? = onPage { view.engine.executeScript(script) }

    /** The text of the JavaScript [script], for example `document.title`. */
    fun text(script: String): String = eval("String($script)") as String

    /** Waits until the JavaScript [condition] is true. It fails after 30 s. */
    fun waitUntil(condition: String) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS)
        while (eval("Boolean($condition)") != true) {
            check(System.nanoTime() < end) { "after $TIMEOUT_SECONDS s, this is not true: $condition" }
            Thread.sleep(POLL_MILLIS)
        }
    }

    /** The messages of the errors of the scripts of the page since the last [load]. */
    fun errors(): String = text("testErrors.join('\\n')")

    /** The messages of the console since the last [load], one on each line, each with its source and its line. */
    fun console(): String = console.joinToString("\n")

    /**
     * The failures of the layout of the page at the size of the window, one for each element: the page scrolls
     * sideways, an element goes past the right edge, or an image does not load. These are the checks of the skill
     * `create-website` (`references/quality.md`). An element in a box that scrolls or clips sideways, for example a
     * block of code, a table or a text with an ellipsis, does not count: the reader scrolls the box, not the page.
     */
    fun layoutFailures(): List<String> = text(LAYOUT_FAILURES).split('\n').filter { it.isNotEmpty() }

    /**
     * Makes the window as tall as the page, up to [MAX_HEIGHT] px, and writes an image of it to the PNG [file]. A page
     * that fills the window keeps the height of the window.
     */
    fun pageScreenshot(file: File) {
        resize(text("innerWidth").toDouble().toInt(), minOf(MAX_HEIGHT, text("document.documentElement.scrollHeight").toDouble().toInt()))
        screenshot(file)
    }

    /** Writes an image of the window to the PNG [file]. */
    fun screenshot(file: File) {
        val image = onPage { view.snapshot(null, null) }
        val png = BufferedImage(image.width.toInt(), image.height.toInt(), BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until png.height) for (x in 0 until png.width) png.setRGB(x, y, image.pixelReader.getArgb(x, y))
        file.parentFile.mkdirs()
        ImageIO.write(png, "png", file)
    }

    private companion object {
        const val WIDTH = 1400.0
        const val HEIGHT = 900.0
        const val TIMEOUT_SECONDS = 30L
        const val POLL_MILLIS = 20L
        const val LOAD_ATTEMPTS = 3
        const val MAX_HEIGHT = 32000

        /** The script of [layoutFailures]: each failure, one on each line, at most 20. */
        const val LAYOUT_FAILURES = """(() => {
            const fails = [];
            const scrolls = el => ['auto', 'scroll', 'hidden', 'clip'].includes(getComputedStyle(el).overflowX);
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

        /** The console of each browser, by its view. JavaFX has one listener of the console for all the views. */
        val consoles = WeakHashMap<WebView, ConcurrentLinkedQueue<String>>()

        /** JavaFX starts one time in each JVM. Monocle draws the page in memory with the software renderer. */
        val platform: Unit by lazy {
            System.setProperty("glass.platform", "Monocle")
            System.setProperty("monocle.platform", "Headless")
            // The screen of Monocle: a window that is larger than the screen fails to draw.
            System.setProperty("headless.geometry", "1440x${MAX_HEIGHT}-32")
            System.setProperty("prism.order", "sw")
            val started = CountDownLatch(1)
            Platform.startup(started::countDown)
            started.await()
            Platform.setImplicitExit(false)
            WebConsoleListener.setDefaultListener { view, message, line, source -> consoles[view]?.add("$source:$line: $message") }
        }

        /** Runs [f] on the thread of JavaFX, and returns its result. The page is only safe to use on that thread. */
        fun <T> onPage(f: () -> T): T {
            platform
            val task = FutureTask(f)
            Platform.runLater(task)
            return task.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
        }
    }
}
