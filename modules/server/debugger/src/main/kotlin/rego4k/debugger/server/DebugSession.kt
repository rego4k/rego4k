package rego4k.debugger.server

import org.http4k.core.HttpHandler
import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.OK
import org.http4k.server.Http4kServer
import org.http4k.server.SunHttp
import org.http4k.server.asServer
import rego4k.Rego
import rego4k.debugger.signals.Signals
import rego4k.debugger.signals.SourceFile
import rego4k.debugger.tools.opa.Tests
import java.awt.Desktop
import java.io.Closeable
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference

/**
 * A dedicated HTTP server of the time-travelling debugger for one failed Rego test or a full suite of failed tests.
 *
 * `GET /` opens the debugger paused at the failing step of the selected test (or at step 1 with `?at=start`), with a
 * sidebar listing all failed rules grouped by package, the `Test` tool available in Edit mode, and top-bar buttons to
 * continue (`POST /_continue`) or run the rest of the suite (`POST /_wait_for_suite`).
 */
class DebugSession(
    val handler: HttpHandler,
    private val server: Http4kServer,
    private val done: CountDownLatch,
    private val decision: AtomicReference<SessionDecision>,
) : Closeable {
    /** The local URL of this debug session. */
    val uri: URI = URI("http://localhost:${server.port()}/")

    /** Blocks until the user clicks **Continue test run** or **Run rest of suite**, or the thread is interrupted. */
    fun awaitDecision(): SessionDecision {
        try {
            done.await()
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        return decision.get()
    }

    /** Blocks until the user ends this session or the thread is interrupted. */
    fun awaitDone() {
        awaitDecision()
    }

    /** Marks the session done and stops the HTTP server. */
    override fun close() {
        done.countDown()
        server.stop()
    }

    companion object {
        /** Starts a single-test debugger session on a free localhost port for [query] over [files]. */
        @JvmStatic
        @JvmOverloads
        fun start(
            rego: Rego,
            files: List<SourceFile>,
            title: String,
            query: String,
            focusFile: String? = null,
            allowWaitForSuite: Boolean = false,
        ): DebugSession = startSuite(
            rego = rego,
            files = files,
            failures = listOf(FailedTest.forQuery(title, query, focusFile)),
            summary = null,
            allowWaitForSuite = allowWaitForSuite,
        )

        /**
         * Starts a multi-failure debugger session on a free localhost port for [failures] over [files].
         *
         * [summary] shows the full suite counts (failed, passed and skipped) in the top bar when non-null. If
         * [allowWaitForSuite] is true, the top bar also shows **Run rest of suite** (`POST /_wait_for_suite`).
         */
        @JvmStatic
        @JvmOverloads
        fun startSuite(
            rego: Rego,
            files: List<SourceFile>,
            failures: List<FailedTest>,
            summary: SuiteSummary? = null,
            allowWaitForSuite: Boolean = false,
        ): DebugSession {
            require(failures.isNotEmpty()) { "DebugSession requires at least one failed test" }
            val done = CountDownLatch(1)
            val decision = AtomicReference(SessionDecision.CONTINUE)
            val tools = listOf(Tests())
            val apiDebugger = Debugger(rego, catalog = null, tools = tools)
            val handler: HttpHandler = { request ->
                when {
                    request.method == GET && request.uri.path == "/" ->
                        renderTest(rego, files, failures, summary, allowWaitForSuite, tools, request)
                    request.method == POST && request.uri.path == "/_continue" -> {
                        decision.compareAndSet(SessionDecision.CONTINUE, SessionDecision.CONTINUE)
                        done.countDown()
                        htmlResponse("Test run resumed. You can close this tab.")
                    }
                    request.method == POST && request.uri.path == "/_wait_for_suite" -> {
                        decision.set(SessionDecision.WAIT_FOR_SUITE)
                        done.countDown()
                        htmlResponse("Running the rest of the test suite. The debugger will open with all failed rules when the suite finishes.")
                    }
                    else -> apiDebugger(request)
                }
            }
            val server = handler.asServer(SunHttp(0)).start()
            return DebugSession(handler, server, done, decision)
        }

        /** Starts a single-test [DebugSession], opens it in the browser, waits until the user continues, and stops the server. */
        @JvmStatic
        @JvmOverloads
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

        /** Starts a multi-failure [DebugSession], opens it in the browser, waits until the user continues, and stops the server. */
        @JvmStatic
        @JvmOverloads
        fun debugSuite(
            rego: Rego,
            files: List<SourceFile>,
            failures: List<FailedTest>,
            summary: SuiteSummary? = null,
            openBrowser: (URI) -> Unit = ::browse,
        ) {
            startSuite(rego, files, failures, summary).use { session ->
                openBrowser(session.uri)
                System.err.println("Debugging ${failures.size} failed Rego test(s) at ${session.uri} (click 'Continue test run' in the browser to resume)")
                session.awaitDone()
            }
        }

        /** Opens [uri] in the default desktop browser if supported. */
        @JvmStatic
        fun browse(uri: URI) {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                runCatching { Desktop.getDesktop().browse(uri) }
            }
        }

        private fun renderTest(
            rego: Rego,
            files: List<SourceFile>,
            failures: List<FailedTest>,
            summary: SuiteSummary?,
            allowWaitForSuite: Boolean,
            tools: List<Tests>,
            request: Request,
        ): Response {
            val filter = request.query("q").orEmpty().trim()
            val requested = request.query("test")?.toIntOrNull()
            val visibleIndices = failures.indices.filter { failures[it].matches(filter) }
            val index = when {
                requested != null && requested in failures.indices -> requested
                visibleIndices.isNotEmpty() -> visibleIndices.first()
                else -> 0
            }
            val atStart = request.query("at") == "start"
            val selected = failures[index]
            val initial = initialSignals(files, selected.fullName, selected.file)
            val frame = sessionFrame(failures, index, atStart, summary, allowWaitForSuite, filter)
            val debugger = Debugger(rego, catalog = null, frame = frame, tools = tools)
            return if (atStart) debugger.started(initial) else debugger.startedAtFailure(initial)
        }

        private fun initialSignals(files: List<SourceFile>, query: String, focusFile: String?): Signals {
            val base = Signals.of(files, query, "")
            val focus = focusFile?.let { file -> files.indexOfFirst { it.name == file } } ?: -1
            return if (focus >= 0) base.focused(focus) else base
        }

        private fun htmlResponse(message: String): Response =
            Response(OK)
                .header("Content-Type", "text/html; charset=utf-8")
                .body("<!doctype html><html><body style=\"font-family:sans-serif;padding:2rem\">$message</body></html>")
    }
}
