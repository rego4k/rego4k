package rego4k.debugger.server

import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Response
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.http4k.datastar.DatastarEvent.PatchElements
import org.http4k.datastar.DatastarEvent.PatchSignals
import org.http4k.lens.datastarEvents
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.debugger.scripts.Script
import rego4k.debugger.replays.Breakpoint
import rego4k.debugger.signals.Signals
import rego4k.debugger.signals.SourceFile
import rego4k.debugger.signals.readSignals
import rego4k.debugger.signals.writeSignals
import rego4k.stdlib.stdlib
import java.io.File
import java.security.MessageDigest
import rego4k.re2.Re2Engine

/**
 * The HTTP API of the debugger, with the server in memory. The server keeps no state: a request with the signals gives
 * a response, and the same signals give the same response, also from another instance of the server.
 */
class DebuggerTest {
    private val debugger = Debugger(Rego(Builtins.Pure.stdlib(Re2Engine), cache = RegoCache()))

    @Test
    fun `a start pauses at the first step in a policy file, and records the provided values`() {
        val (signals, html) = post("/api/commands/start", Signals.EXAMPLE)
        assertEquals(5, signals.step)
        assertEquals("policy.rego", signals.source.name)
        assertNotNull(signals.recorded)
        assertTrue(html.startsWith("""<div id="debugger">""")) { html }
        assertTrue(html.contains("Paused at step 5: Enter data.app.allow")) { html }
    }

    @Test
    fun `the same signals give the same response, also from another instance of the server`() {
        val started = post("/api/commands/start", Signals.EXAMPLE.copy(breakpoints = setOf(Breakpoint("policy.rego", 12)))).first
        val request = Request(POST, "/api/commands/continue").body(writeSignals(started))
        val first = debugger(request).bodyString()
        assertEquals(first, debugger(request).bodyString())
        assertEquals(first, Debugger(Rego(Builtins.Pure.stdlib(Re2Engine))).invoke(request).bodyString())
        assertTrue(first.contains("Paused at step")) { first }
    }

    @Test
    fun `in a replay, a step patches only the parts that change, and a start or an edit replaces the layout`() {
        val (started, layout) = post("/api/commands/start", Signals.EXAMPLE)
        assertTrue(layout.startsWith("""<div id="debugger">""")) { layout }
        assertEquals(setOf("source", "input", "data", "output", "result", "catalog", "tools"), started.views.keys)
        // The steps 1 and 2 are in the query, and step 2 reads no document. Thus the source, the input, the data, the output and the result stay.
        val first = post("/api/steps/1", started).first
        val (stepped, parts) = post("/api/commands/step_into", first)
        assertEquals(listOf("toolbar", "messages", "explorer", "step", "bindings", "trace", "breakpoints"), Regex("id=\"part-([a-z]+)\"").findAll(parts).map { it.groupValues[1] }.toList())
        assertEquals(started.views - "source", stepped.views - "source")
        assertTrue(post("/api/edit", stepped).second.startsWith("""<div id="debugger">"""))
    }

    @Test
    fun `each command replays the query to its step`() {
        var signals = post("/api/commands/start", Signals.EXAMPLE).first
        signals = post("/api/commands/step_into", signals).first
        assertEquals(6, signals.step)
        signals = post("/api/steps/2", signals).first
        signals = post("/api/commands/step_over", signals).first
        assertTrue(signals.step > 10) { "the steps of the rule ran without a pause: ${signals.step}" }
        val back = post("/api/commands/step_back", signals).first
        assertEquals(signals.step - 1, back.step)
    }

    @Test
    fun `a step of the trace replays the query to that step, back or forward`() {
        val started = post("/api/commands/start", Signals.EXAMPLE).first
        val (forward, html) = post("/api/steps/20", started)
        assertEquals(20, forward.step)
        assertTrue(html.contains("Paused at step 20:")) { html }
        assertEquals(3, post("/api/steps/3", forward).first.step)
        assertEquals(0, post("/api/steps/3", Signals.EXAMPLE).first.step)
    }

    @Test
    fun `a continue without a breakpoint runs to the end, and the commands after the end stay at the end`() {
        val started = post("/api/commands/start", Signals.EXAMPLE).first
        val (end, html) = post("/api/commands/continue", started)
        assertTrue(html.contains("Done after ${end.step - 1} steps: 1 solution.")) { html }
        assertEquals(end, post("/api/commands/step_into", end).first)
    }

    @Test
    fun `while the page edits, a step has no effect, and a focus saves the editors into the file`() {
        val edited = Signals.EXAMPLE.copy(editor = "package other\n")
        val stepped = post("/api/commands/step_into", edited).first
        assertEquals(0, stepped.step)
        val policy = SourceFile("policy.rego", "package other\n")
        assertEquals(listOf(policy, Signals.EXAMPLE.files[1]), stepped.files)
        val added = post("/api/files/add", edited.copy(path = "lib/admins.rego")).first
        assertEquals(listOf(policy, Signals.EXAMPLE.files[1], SourceFile("lib/admins.rego", "package lib\n")), added.files)
        assertEquals(2, added.focus)
        assertEquals("package lib\n", added.editor)
        assertEquals("package other\n", post("/api/focus/0", added).first.editor)
        val renamed = post("/api/files/rename", added.copy(path = "lib/admin.rego")).first
        assertEquals(listOf(policy, Signals.EXAMPLE.files[1], SourceFile("lib/admin.rego", "package lib\n")), renamed.files)
        assertEquals(listOf(policy, Signals.EXAMPLE.files[1]), post("/api/files/delete", renamed).first.files)
    }

    @Test
    fun `a folder of the explorer closes and opens again`() {
        val closed = post("/api/folders/0", Signals.EXAMPLE).first
        assertEquals(setOf(listOf("app")), closed.closed)
        assertEquals(emptySet<List<String>>(), post("/api/folders/0", closed).first.closed)
    }

    @Test
    fun `a module with an error shows the error, and the page edits again`() {
        val (signals, html) = post("/api/commands/start", Signals.EXAMPLE.copy(editor = "package app\nallow if {"))
        assertEquals(0, signals.step)
        assertTrue(html.contains("rego_parse_error")) { html }
        assertTrue(html.contains("status error")) { html }
    }

    @Test
    fun `a change of a text patches only its errors with their marks, not the colours and not the signals`() {
        val response = debugger(Request(POST, "/api/texts/editor").body(writeSignals(Signals.EXAMPLE.copy(editor = "package app\nallow if {"))))
        assertEquals(OK, response.status)
        val events = response.datastarEvents()
        assertEquals(emptyList<PatchSignals>(), events.filterIsInstance<PatchSignals>())
        val html = events.filterIsInstance<PatchElements>().single().elements.single().value
        val hash = "package app\nallow if {".hashCode()
        assertTrue(html.startsWith("""<div class="text-errors" id="errors-editor" data-hash="$hash" data-marks="[[21,""")) { html }
        assertTrue(html.contains("rego_parse_error")) { html }
        assertEquals(NOT_FOUND, debugger(Request(POST, "/api/texts/path").body(writeSignals(Signals.EXAMPLE))).status)
    }

    @Test
    fun `signals that are not correct are a bad request`() {
        assertEquals(BAD_REQUEST, debugger(Request(POST, "/api/commands/start").body("{}")).status)
        assertEquals(NOT_FOUND, debugger(Request(POST, "/api/commands/jump").body(writeSignals(Signals.EXAMPLE))).status)
    }

    @Test
    fun `the server serves the page with the signals, Datastar 1_0_5 and the OpenAPI description`() {
        val page = debugger(Request(GET, "/"))
        assertEquals(OK, page.status)
        assertTrue(page.bodyString().contains("<title>Debugger - rego4k</title>"))
        assertTrue(page.bodyString().contains("data-signals="))
        val datastar = debugger(Request(GET, "/datastar.js"))
        assertEquals(OK, datastar.status)
        assertTrue(datastar.bodyString().startsWith("// Datastar v1.0.5"))
        val openApi = debugger(Request(GET, "/openapi.json")).bodyString()
        for (path in listOf("/api/commands/{command}", "/api/edit", "/api/texts/{field}", "/api/focus/{index}", "/api/folders/{index}", "/api/files/add", "/api/files/rename", "/api/files/delete", "/api/bundles/{name}", "/api/examples/{index}", "/api/format", "/api/steps/{step}", "/api/generated-vars", "/api/breakpoints/{row}")) {
            assertTrue(openApi.contains("\"$path\"")) { "$path is not in $openApi" }
        }
    }

    @Test
    fun `the server serves each script from its file in the package scripts, and the page loads each script`() {
        val sha256 = { bytes: ByteArray -> MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) } }
        val page = debugger(Request(GET, "/")).bodyString()
        for (script in Script.entries) {
            val served = debugger(Request(GET, "/${script.fileName}"))
            assertEquals(OK, served.status)
            assertEquals("text/javascript; charset=utf-8", served.header("Content-Type"))
            assertEquals(sha256(File("src/main/kotlin/rego4k/debugger/scripts/${script.fileName}").readBytes()), sha256(served.body.payload.array()))
            assertTrue(page.contains("""<script type="module" src="${script.fileName}"></script>""")) { script.fileName }
        }
    }

    @Test
    fun `the file of Datastar is the bundle with Rocket of the release 1_0_5`() {
        val digest = MessageDigest.getInstance("SHA-256").digest(File("src/main/kotlin/rego4k/debugger/scripts/datastar.js").readBytes())
        assertEquals("9a79a02152dcb1fed31a8bb5352bc807fdf29f7ceb2e2c02732c9f9730ea5f93", digest.joinToString("") { "%02x".format(it) })
    }

    @Test
    fun `startedAtFailure pauses at the failing expression in a policy file and falls back to start for a valued rule`() {
        val failingPolicy = SourceFile(
            "authz_test.rego",
            """
            package authz_test

            test_denied if {
                "root" in data.roles
            }

            test_false := false
            """.trimIndent(),
        )
        val dataFile = SourceFile(SourceFile.DATA_FILE, """{"roles": ["admin"]}""")

        val failedHtml = debugger.startedAtFailure(Signals.of(listOf(failingPolicy, dataFile), "data.authz_test.test_denied", "")).bodyString()
        assertTrue(failedHtml.contains("Paused at step")) { failedHtml }
        assertTrue(failedHtml.contains("Fail")) { failedHtml }
        assertTrue(failedHtml.contains("data.roles")) { failedHtml }

        val valuedHtml = debugger.startedAtFailure(Signals.of(listOf(failingPolicy, dataFile), "data.authz_test.test_false", "")).bodyString()
        assertTrue(valuedHtml.contains("Paused at step")) { valuedHtml }
        assertTrue(valuedHtml.contains("Enter data.authz_test.test_false")) { valuedHtml }
    }

    /** Posts the [signals] to the action at [path], and returns the signals and the HTML of the response. */
    private fun post(path: String, signals: Signals): Pair<Signals, String> {
        val response: Response = debugger(Request(POST, path).body(writeSignals(signals)))
        assertEquals(OK, response.status, response.bodyString())
        val events = response.datastarEvents()
        val patched = events.filterIsInstance<PatchSignals>().single().signals.single().value
        val html = events.filterIsInstance<PatchElements>().single().elements.single().value
        return readSignals(patched) to html
    }
}
