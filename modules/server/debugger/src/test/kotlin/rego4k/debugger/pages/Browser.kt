package rego4k.debugger.pages

import javafx.application.Platform
import javafx.concurrent.Worker
import javafx.scene.Scene
import javafx.scene.web.WebView
import javafx.stage.Stage
import java.awt.image.BufferedImage
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO

/**
 * A headless browser for the tests of the page: the WebKit engine of JavaFX ([WebView]) on Monocle, the headless
 * platform of JavaFX. It needs no display and no browser on the machine. Its JavaScript engine has the features of
 * Safari 18, for example `fetch`, `async` functions and `structuredClone`.
 *
 * Each browser has its own [storage] directory, so the local storage of one test does not change another test.
 *
 * ```
 * val browser = Browser(storage)
 * browser.load("http://localhost:8181/")
 * browser.eval("document.getElementById('start').click()")   // Datastar posts the start
 * browser.waitUntil("document.getElementById('status').textContent.startsWith('Paused')")
 * ```
 */
class Browser(storage: File) {
    private val view: WebView = onPage {
        WebView().also { view ->
            view.engine.userDataDirectory = storage
            Stage().apply { scene = Scene(view, WIDTH, HEIGHT) }.show()
        }
    }

    /**
     * Loads the page at [url], and waits until the page and its scripts are loaded. It fails if the load fails.
     *
     * The load worker of JavaFX succeeds when the parser is at the end of the HTML (`document.readyState` is
     * `interactive`). At that time, the browser has not run the module scripts. Thus the function also waits until
     * `document.readyState` is `complete`, after the browser ran all the scripts of the page.
     */
    fun load(url: String) {
        val loaded = CountDownLatch(1)
        var state: Worker.State? = null
        onPage {
            view.engine.loadWorker.stateProperty().addListener { _, _, next ->
                state = next
                if (next == Worker.State.SUCCEEDED || next == Worker.State.FAILED) loaded.countDown()
            }
            view.engine.load(url)
        }
        check(loaded.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) { "the page $url did not load" }
        check(state == Worker.State.SUCCEEDED) { "the load of $url failed" }
        waitUntil("document.readyState === 'complete'")
        // The errors of the scripts of the page, for [errors].
        eval("window.testErrors = []; window.addEventListener('error', (e) => testErrors.push(e.message))")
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

    /** Writes an image of the page to the PNG [file]. */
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

        /** JavaFX starts one time in each JVM. Monocle draws the page in memory with the software renderer. */
        val platform: Unit by lazy {
            System.setProperty("glass.platform", "Monocle")
            System.setProperty("monocle.platform", "Headless")
            System.setProperty("prism.order", "sw")
            val started = CountDownLatch(1)
            Platform.startup(started::countDown)
            started.await()
            Platform.setImplicitExit(false)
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
