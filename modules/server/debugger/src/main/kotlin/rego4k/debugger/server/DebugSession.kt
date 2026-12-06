package rego4k.debugger.server

import kotlinx.html.ButtonType
import kotlinx.html.FormMethod
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.form
import kotlinx.html.head
import kotlinx.html.lang
import kotlinx.html.meta
import kotlinx.html.span
import kotlinx.html.style
import kotlinx.html.title
import kotlinx.html.unsafe
import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.routing.bind
import org.http4k.routing.routes
import org.http4k.server.Http4kServer
import org.http4k.server.SunHttp
import org.http4k.server.asServer
import rego4k.Rego
import rego4k.debugger.components.PageFrame
import rego4k.debugger.signals.Signals
import rego4k.debugger.signals.SourceFile
import java.awt.Desktop
import java.io.Closeable
import java.net.URI
import java.util.concurrent.CountDownLatch

/**
 * A dedicated single-session HTTP server of the time-travelling debugger, for example for one failed Rego test.
 *
 * `GET /` opens the debugger already paused at the start of the query, with no bundle catalog or extra tools, and a top
 * bar with a **Continue test run** button (`POST /_continue`). Clicking the button releases [awaitDone] and stops the
 * server when closed.
 */
class DebugSession(
    val handler: HttpHandler,
    private val server: Http4kServer,
    private val done: CountDownLatch,
) : Closeable {
    /** The local URL of this debug session. */
    val uri: URI = URI("http://localhost:${server.port()}/")

    /** Blocks until the user clicks **Continue test run** or the thread is interrupted. */
    fun awaitDone() {
        try {
            done.await()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    /** Marks the session done and stops the HTTP server. */
    override fun close() {
        done.countDown()
        server.stop()
    }

    companion object {
        /** Starts a single-session debugger server on a free localhost port for [query] over [files]. */
        fun start(
            rego: Rego,
            files: List<SourceFile>,
            title: String,
            query: String,
            focusFile: String? = null,
        ): DebugSession {
            val done = CountDownLatch(1)
            val initial = initialSignals(files, query, focusFile)
            val debugger = Debugger(rego, catalog = null, frame = sessionFrame(title), tools = emptyList())
            val handler = routes(
                "/" bind GET to { debugger.started(initial) },
                "/_continue" bind POST to {
                    done.countDown()
                    Response(OK)
                        .header("Content-Type", "text/html; charset=utf-8")
                        .body("<!doctype html><html><body style=\"font-family:sans-serif;padding:2rem\">Test run resumed. You can close this tab.</body></html>")
                },
                "/" bind debugger,
            )
            val server = handler.asServer(SunHttp(0)).start()
            return DebugSession(handler, server, done)
        }

        /** Starts a [DebugSession], opens it in the browser, waits until the user continues, and stops the server. */
        fun debug(
            rego: Rego,
            files: List<SourceFile>,
            title: String,
            query: String,
            focusFile: String? = null,
            openBrowser: (URI) -> Unit = ::browse,
        ) {
            start(rego, files, title, query, focusFile).use { session ->
                openBrowser(session.uri)
                System.err.println("Debugging $title at ${session.uri} (click 'Continue test run' in the browser to resume)")
                session.awaitDone()
            }
        }

        /** Opens [uri] in the default desktop browser if supported. */
        fun browse(uri: URI) {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                runCatching { Desktop.getDesktop().browse(uri) }
            }
        }

        private fun initialSignals(files: List<SourceFile>, query: String, focusFile: String?): Signals {
            val base = Signals.of(files, query, "")
            val focus = focusFile?.let { file -> files.indexOfFirst { it.name == file } } ?: -1
            return if (focus >= 0) base.focused(focus) else base
        }

        private fun sessionFrame(label: String) = PageFrame { page ->
            lang = "en"
            head {
                meta(charset = "utf-8")
                meta(name = "viewport", content = "width=device-width, initial-scale=1")
                title("$label - ${page.title} - rego4k")
                page.head(this)
                style {
                    unsafe {
                        raw(
                            """
                            body.test-debug { display: flex; flex-direction: column; height: 100%; margin: 0; }
                            .test-debug-bar { display: flex; align-items: center; justify-content: space-between; gap: 1rem; padding: 0.5rem 1rem; background: var(--panel); border-bottom: 1px solid var(--border, #333); font-family: var(--sans, sans-serif); font-size: 0.9rem; }
                            .test-debug-bar button { padding: 0.35rem 0.75rem; cursor: pointer; font-weight: 600; }
                            .test-debug-main { flex: 1; min-height: 0; display: flex; flex-direction: column; }
                            """.trimIndent(),
                        )
                    }
                }
            }
            body(classes = "test-debug") {
                div(classes = "test-debug-bar") {
                    span { +"Failed test: $label" }
                    form(action = "_continue", method = FormMethod.post) {
                        button(type = ButtonType.submit) { +"Continue test run" }
                    }
                }
                div(classes = "test-debug-main") { page.content(this) }
            }
        }
    }
}
