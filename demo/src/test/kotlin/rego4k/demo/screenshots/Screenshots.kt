package rego4k.demo.screenshots

import com.microsoft.playwright.Browser
import com.microsoft.playwright.Locator
import com.microsoft.playwright.Page
import com.microsoft.playwright.Playwright
import com.microsoft.playwright.PlaywrightException
import com.microsoft.playwright.options.ColorScheme
import com.sun.net.httpserver.HttpServer
import org.http4k.server.HttpExchangeHandler
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.debugger.server.DebugSession
import rego4k.debugger.signals.SourceFile
import rego4k.demo.Demo
import rego4k.demo.files.DemoFiles
import rego4k.re2.Re2Engine
import rego4k.stdlib.stdlib
import java.io.File
import java.net.InetSocketAddress
import java.net.URLEncoder

/**
 * Takes the screenshots of the website (https://rego4k.dev) from the demo, with Playwright and Chromium. The task
 * `screenshots` runs it with two arguments: the directory of the images, and `true` if the screenshots are required.
 *
 * Each build takes the screenshots again, so they show the debugger as it is. The program takes each screenshot in the
 * light and in the dark colour scheme (`debugger-light.png` and `debugger-dark.png`), and the website shows the one of
 * its theme. The website copies them from the
 * directory. If Chromium is not installed and the screenshots are not required, the program prints why, and takes no
 * screenshot. The workflow `site` installs Chromium (task `installChromium`) and requires them.
 */
fun main(args: Array<String>) {
    val output = File(args[0]).apply { deleteRecursively(); mkdirs() }
    val required = args.getOrNull(1).toBoolean()
    val playwright = try {
        Playwright.create()
    } catch (e: RuntimeException) {
        skip(e, required)
        return
    }
    playwright.use {
        val browser = try {
            playwright.chromium().launch()
        } catch (e: PlaywrightException) {
            skip(e, required)
            return
        }
        browser.use {
            DemoServer().use { demo ->
                for ((name, scheme) in SCHEMES) debuggerAtBreakpoint(browser, demo.url, scheme, output.resolve("debugger-$name.png"))
            }
            for ((name, scheme) in SCHEMES) testDebuggerSession(browser, scheme, output.resolve("test-debugger-$name.png"))
        }
    }
}

/** The colour schemes of the screenshots, by the name that ends the file name of each screenshot. */
private val SCHEMES = mapOf("light" to ColorScheme.LIGHT, "dark" to ColorScheme.DARK)

/** Throws the [error] of Playwright if the screenshots are [required]. If not, prints why the program takes no screenshot. */
private fun skip(error: RuntimeException, required: Boolean) {
    if (required) throw error
    val reasons = generateSequence<Throwable>(error) { it.cause }.mapNotNull { it.message?.lineSequence()?.firstOrNull() }
    println("No screenshots: Playwright cannot start Chromium here: ${reasons.joinToString(": ")}")
    println("Run ./gradlew :demo:installChromium to install it. The workflow site installs it, and takes the screenshots.")
}

/** The demo on a free port of `localhost`, with its built-in bundles, as `Main.kt` starts it. */
private class DemoServer : AutoCloseable {
    private val server = HttpServer.create(InetSocketAddress("localhost", 0), 0).apply {
        createContext("/", HttpExchangeHandler(Demo()))
        start()
    }

    val url = "http://localhost:${server.address.port}"

    override fun close() = server.stop(0)
}

/**
 * Steps through the decision of the bundle `orders` in the debugger of the demo, with the order over the limit, to a
 * breakpoint on line 12 of `approval.rego`, and saves the page in the colour [scheme] to [file]. The Input panel then
 * marks the part of the input that the line reads.
 */
private fun debuggerAtBreakpoint(browser: Browser, demo: String, scheme: ColorScheme, file: File) {
    val input = DemoFiles.file("bundles/orders/examples/over-the-limit.json").readText()
    val page = browser.newPage(Browser.NewPageOptions().setViewportSize(1400, 900).setDeviceScaleFactor(2.0).setColorScheme(scheme))
    page.navigate("$demo/debugger/?bundle=orders&query=${encode("data.orders.approval.decision")}&input=${encode(input)}")
    page.waitForFunction("() => document.getElementById('status') !== null")
    page.keyboard().press("Control+Enter")
    page.waitForFunction("() => document.getElementById('status').textContent.startsWith('Paused')")
    page.locator("#explorer .file").filter(Locator.FilterOptions().setHasText("approval.rego")).first().click()
    page.waitForFunction("() => document.getElementById('code').textContent.includes('package orders.approval')")
    page.locator("#code .number").nth(11).click()
    page.waitForFunction("() => document.querySelector('#code .breakpoint') !== null")
    val paused = page.locator("#status").textContent()
    page.keyboard().press("F8")
    page.waitForFunction("(paused) => document.getElementById('status').textContent !== paused", paused)
    page.screenshot(Page.ScreenshotOptions().setPath(file.toPath()))
    page.close()
}

private fun encode(text: String): String = URLEncoder.encode(text, Charsets.UTF_8)

/**
 * Starts a single-test [DebugSession] on a failing Rego test, steps into the failing check, and saves the page in
 * [scheme] to [file] (`test-debugger-light.png` and `test-debugger-dark.png`).
 */
private fun testDebuggerSession(browser: Browser, scheme: ColorScheme, file: File) {
    val rego = Rego(Builtins.Pure.stdlib(Re2Engine), cache = RegoCache(maxBytes = 8L * 1024 * 1024))
    val files = listOf(
        SourceFile(
            "orders/approval.rego",
            """
            package orders.approval

            default allow := false

            allow if {
            	input.amount <= data.limits[input.tier]
            }
            """.trimIndent(),
        ),
        SourceFile(
            "orders/approval_test.rego",
            """
            package orders.approval_test

            import data.orders.approval.allow

            test_standard_order_within_limit if {
            	order := {"tier": "standard", "amount": 1500}
            	allow with input as order
            }
            """.trimIndent(),
        ),
        SourceFile("data.json", """{"limits": {"standard": 1000, "enterprise": 10000}}"""),
    )
    DebugSession.start(
        rego = rego,
        files = files,
        title = "data.orders.approval_test.test_standard_order_within_limit",
        query = "data.orders.approval_test.test_standard_order_within_limit",
        focusFile = "orders/approval_test.rego",
    ).use { session ->
        val page = browser.newPage(Browser.NewPageOptions().setViewportSize(1400, 900).setDeviceScaleFactor(2.0).setColorScheme(scheme))
        page.navigate(session.uri.toString())
        page.waitForFunction("() => document.getElementById('status')?.textContent?.startsWith('Paused')")
        repeat(3) {
            val paused = page.locator("#status").textContent()
            page.keyboard().press("F11")
            page.waitForFunction("(paused) => document.getElementById('status').textContent !== paused", paused)
        }
        page.screenshot(Page.ScreenshotOptions().setPath(file.toPath()))
        page.close()
    }
}
