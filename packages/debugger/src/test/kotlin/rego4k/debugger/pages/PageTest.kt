package rego4k.debugger.pages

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
import rego4k.debugger.DATA
import rego4k.debugger.INDEXED
import rego4k.debugger.INPUT
import rego4k.debugger.MADE
import rego4k.debugger.POLICY
import rego4k.debugger.server.Debugger
import rego4k.debugger.sessions.Sessions
import rego4k.encodings.JsonWriter
import rego4k.stdlib.stdlib
import rego4k.values.Str
import java.io.File
import java.time.Duration

/**
 * The page of the debugger in a headless browser (see [Browser]), with the real server on a free port. Each test
 * writes [POLICY] and the documents into the editors, starts a session and steps through it with the buttons.
 */
class PageTest {
    private lateinit var server: Http4kServer
    private lateinit var browser: Browser

    @BeforeEach
    fun start(@TempDir storage: File) {
        server = Debugger(Rego(Builtins.stdlib), Pages(), Sessions(limit = 4, idle = Duration.ofMinutes(1))).asServer(SunHttp(0)).start()
        browser = Browser(storage)
        browser.load("http://localhost:${server.port()}/")
    }

    @AfterEach
    fun stop() {
        assertEquals("", browser.errors())
        server.stop()
    }

    @Test
    fun `the page pauses at a breakpoint, and shows the line, the bindings and the read in the input`() {
        debug("x := data.app.allow")
        assertEquals("Paused at step 1: Enter query", status())
        tab("policy.rego")
        browser.eval("document.querySelectorAll('#code .number')[6].click()")
        assertEquals("7", browser.text("document.querySelector('#code .breakpoint .number').textContent"))

        click("continue")
        assertEquals("7", browser.text("document.querySelector('#code .current .number').textContent"))
        assertEquals("role in data.admins", browser.text("document.querySelector('#code .mark').textContent"))
        assertEquals("role=\"dev\"", bindings())
        assertEquals("input[\"user\"][\"roles\"]", browser.text("document.getElementById('read').textContent"))
        assertEquals(listOf("\"roles\": [", "\"dev\",", "\"admin\"", "]"), rows("input-tree", "hit"))
    }

    @Test
    fun `the steps show the read in the data, and the output document grows`() {
        debug("x := data.app")
        click("step_into")
        assertEquals("Paused at step 2: Enter expr x := data.app", status())
        click("step_over")
        assertTrue(status().startsWith("Paused at step")) { status() }
        assertTrue(rows("output-tree", "changed").isNotEmpty()) { "the last value of the output document has no highlight" }

        clickUntilDone("continue")
        assertEquals(listOf("\"deny\": [", "\"item b costs too much\"", "]"), rows("output-tree", "changed"))
        assertTrue(browser.text("document.getElementById('result').textContent").contains("\"allow\": true"))
    }

    @Test
    fun `the keys step through the policy`() {
        debug("x := data.app.allow")
        key("F11")
        assertEquals("Paused at step 2: Enter expr x := data.app.allow", status())
        key("F10")
        assertEquals("Paused at step 20: Exit expr x := data.app.allow {x: true}", status())
    }

    @Test
    fun `the page shows the error of a module that does not parse`() {
        setEditors("package app\nallow if {", "data.app.allow")
        val before = status()
        browser.eval("document.getElementById('start').click()")
        browser.waitUntil("document.getElementById('status').textContent !== ${js(before)}")
        assertTrue(status().contains("rego_parse_error")) { status() }
        assertEquals("status error", browser.text("document.getElementById('status').className"))
    }

    @Test
    fun `the code view shows the query and its steps`() {
        debug("x := data.app.allow")
        assertEquals("Query", browser.text("document.querySelector('#tabs .active').textContent"))
        click("step_into")
        assertEquals("1", browser.text("document.querySelector('#code .current .number').textContent"))
        assertEquals("x := data.app.allow", browser.text("document.querySelector('#code .mark').textContent"))
    }

    @Test
    fun `the code view marks the rules that the rule index skips`() {
        setEditors(INDEXED, "x := data.app.allow")
        click("start")
        while (!status().contains("Index data.app.allow")) click("step_into")
        assertEquals("4", browser.text("document.querySelector('#code .skipped .number').textContent"))
        assertEquals("skipped by the rule index", browser.text("document.querySelector('#code .skipped .note').textContent"))
    }

    @Test
    fun `the input shows the part of a value that the policy made`() {
        setEditors(MADE, "x := data.app.merged")
        click("start")
        while (!status().contains("Read m.roles[0]")) click("step_into")
        assertEquals("m[\"roles\"][0]: a value that the policy made, from input[\"user\"][\"roles\"][0]", browser.text("document.getElementById('read').textContent"))
        assertEquals(listOf("\"dev\","), rows("input-tree", "hit"))
    }

    @Test
    fun `two tabs have a session each`(@TempDir storage: File) {
        val other = Browser(storage)
        other.load("http://localhost:${server.port()}/")
        debug("x := data.app.allow")
        val first = browser
        browser = other
        debug("x := data.app.deny")
        click("step_into")
        assertEquals("Paused at step 2: Enter expr x := data.app.deny", status())
        browser = first
        click("step_into")
        assertEquals("Paused at step 2: Enter expr x := data.app.allow", status())
    }

    @Test
    fun `a screenshot of the page at a breakpoint`() {
        debug("x := data.app")
        tab("policy.rego")
        browser.eval("document.querySelectorAll('#code .number')[11].click()")
        click("continue")
        click("step_into")
        click("step_into")
        assertEquals("item[\"price\"] = input[\"items\"][0][\"price\"]", browser.text("document.getElementById('read').textContent"))
        browser.screenshot(File("build/screenshots/debugger.png"))
        assertTrue(File("build/screenshots/debugger.png").length() > 0)
    }

    /** Writes [POLICY], the query and the documents into the editors, and starts a session. */
    private fun debug(query: String) {
        setEditors(POLICY, query)
        click("start")
    }

    private fun setEditors(policy: String, query: String) {
        browser.eval(
            """
            document.getElementById('editor').value = ${js(policy)};
            document.getElementById('query').value = ${js(query)};
            document.getElementById('input').value = ${js(INPUT)};
            document.getElementById('data').value = ${js(DATA)};
            """,
        )
    }

    /** Clicks the button [id], and waits until the status line shows the next pause or the end. */
    private fun click(id: String) {
        val before = status()
        browser.eval("document.getElementById('$id').click()")
        browser.waitUntil("document.getElementById('status').textContent !== ${js(before)}")
        assertEquals("status", browser.text("document.getElementById('status').className")) { status() }
    }

    /** Presses the [key] on the page, and waits until the status line changes. */
    private fun key(key: String) {
        val before = status()
        browser.eval("document.dispatchEvent(new KeyboardEvent('keydown', {key: '$key'}))")
        browser.waitUntil("document.getElementById('status').textContent !== ${js(before)}")
    }

    private fun clickUntilDone(id: String) {
        while (status().startsWith("Paused")) click(id)
    }

    /** Shows the source of the tab [name] in the code view. */
    private fun tab(name: String) {
        browser.eval("[...document.querySelectorAll('#tabs button')].find((b) => b.textContent === ${js(name)}).click()")
    }

    private fun status() = browser.text("document.getElementById('status').textContent")

    /** The bindings in the table, as `name=value` lines. */
    private fun bindings() =
        browser.text("[...document.querySelectorAll('#bindings tr')].map((r) => r.cells[0].textContent + '=' + r.cells[1].textContent).join('\\n')")

    /** The text of the rows of the JSON tree [tree] that have the class [mark], without the indent. */
    private fun rows(tree: String, mark: String): List<String> =
        browser.text("[...document.querySelectorAll('#$tree .$mark')].map((r) => r.textContent.trim()).join('\\n')").lines().filter { it.isNotEmpty() }
}

/** The JavaScript string literal of [text]. */
private fun js(text: String) = JsonWriter.write(Str(text)).toString()
