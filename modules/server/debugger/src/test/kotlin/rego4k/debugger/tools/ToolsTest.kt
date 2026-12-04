package rego4k.debugger.tools

import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import rego4k.Rego
import rego4k.ast.encodings.AstJson
import rego4k.encodings.AstJsonText
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.debugger.POLICY
import rego4k.debugger.pages.DebuggerPage
import rego4k.debugger.server.Debugger
import rego4k.debugger.tools.opa.OPA_TOOLS
import rego4k.re2.Re2Engine
import rego4k.stdlib.stdlib

/** The tools below the editors of the debugger, in `DatastarWebDriver`: a user clicks a tool and reads its output. */
class ToolsTest {
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine), cache = RegoCache())
    private val page = DebuggerPage(Debugger(rego))

    /** Replaces the text of the editor [id] with the [text], as a user does. */
    private fun replace(id: String, text: String) {
        page.driver.findElement(By.id(id)).clear()
        page.type(id, text)
    }

    @Test
    fun `the first view has a button for each tool, and no output`() {
        assertEquals(OPA_TOOLS.map { it.label }, page.texts(".tool-bar button"))
        assertEquals(emptyList<String>(), page.texts("#tool-output"))
    }

    @Test
    fun `Test on the example tells that the modules have no tests`() {
        page.click("tool-test")
        assertEquals("Test The modules have no tests. A test is a rule whose name starts with test_.", page.text("tool-summary"))
        assertEquals(emptyList<String>(), page.texts("#tests li"))
    }

    @Test
    fun `Test runs the tests of the modules, and shows each test with its outcome, its location and its message`() {
        replace("editor", TESTED)
        page.click("tool-test")
        assertEquals("Test FAIL: 1/2", page.text("tool-summary"))
        assertEquals(listOf("PASS", "FAIL"), page.texts("#tests .outcome"))
        assertEquals(listOf("data.app.test_admin_is_allowed", "data.app.test_dev_is_allowed"), page.texts("#tests .name"))
        assertEquals(listOf("policy.rego:7", "policy.rego:11"), page.texts("#tests .location"))
        assertEquals(listOf("roles: [\"dev\"]"), page.texts("#tests .message"))
        assertEquals(TESTED.trim(), page.text("editor").trim())
    }

    @Test
    fun `Test with an empty module or a module that does not compile shows the error`() {
        replace("editor", "")
        page.click("tool-test")
        assertEquals("Test The modules do not compile.", page.text("tool-summary"))
        assertTrue(page.text("tool-text").isNotEmpty())
        replace("editor", "package app\n\nallow if undefined_function(1)\n")
        page.click("tool-test")
        assertTrue(page.text("tool-text").contains("undefined function undefined_function")) { page.text("tool-text") }
    }

    @Test
    fun `Parse shows the AST of the module in the editor, as opa parse --format json writes it`() {
        page.click("tool-parse")
        assertEquals("Parse The AST of policy.rego, as opa parse --format json writes it.", page.text("tool-summary"))
        val module = rego.parser.parseModule(page.text("editor"), "policy.rego")
        assertEquals(AstJsonText.indented(AstJson(notNodes = false).module(module)).trimEnd(), page.text("tool-text").trimEnd())
        assertTrue(page.texts("#tool-text .tok-string").contains("\"package\""))
    }

    @Test
    fun `Parse of a data file, of an empty module and of a module that does not parse tells why it shows no AST`() {
        page.focus("data.json")
        page.click("tool-parse")
        assertEquals("Parse Open a Rego module in the editor to see its AST.", page.text("tool-summary"))
        page.focus("policy.rego")
        replace("editor", "")
        page.click("tool-parse")
        assertEquals("Parse policy.rego does not parse.", page.text("tool-summary"))
        replace("editor", "package app\n\nallow if {")
        page.click("tool-parse")
        assertTrue(page.text("tool-text").contains("rego_parse_error")) { page.text("tool-text") }
    }

    @Test
    fun `Format formats the module in the editor as opa fmt does, and keeps it in the editor`() {
        replace("editor", "package app\nallow if {input.x==1}\n")
        page.click("tool-format")
        assertEquals("Format Formatted policy.rego, as opa fmt does.", page.text("tool-summary"))
        assertEquals("package app\n\nallow if input.x == 1", page.text("editor").trim())
        page.click("tool-format")
        assertEquals("Format policy.rego is formatted already.", page.text("tool-summary"))
    }

    @Test
    fun `Format of an empty module or a module that does not parse keeps the text, and shows the error`() {
        replace("editor", "")
        page.click("tool-format")
        assertEquals("Format policy.rego does not parse, so it cannot be formatted.", page.text("tool-summary"))
        replace("editor", "package app\nallow if {")
        page.click("tool-format")
        assertTrue(page.text("tool-text").contains("rego_parse_error")) { page.text("tool-text") }
        assertEquals("package app\nallow if {", page.text("editor").trim())
        page.focus("data.json")
        page.click("tool-format")
        assertEquals("Format Formatted the JSON documents. Open a Rego module in the editor to format it.", page.text("tool-summary"))
    }

    @Test
    fun `a tool in a replay ends the replay, and the editors show again with the output`() {
        page.debug(POLICY, "x := data.app.allow")
        assertEquals(emptyList<String>(), page.texts(".tool-bar button"))
        page.click("edit")
        page.click("tool-test")
        assertEquals("Write a policy, an input and a query. Then click Debug.", page.status())
        assertEquals(1, page.texts("#tool-summary").size)
    }

    @Test
    fun `a host can leave out the tools, and then the page has no buttons and no routes for them`() {
        val bare = Debugger(rego, tools = emptyList())
        assertEquals(emptyList<String>(), DebuggerPage(bare).texts(".tool-bar button"))
        assertEquals(BAD_REQUEST, bare(Request(POST, "/api/tools/test").header("Content-Type", "application/json").body("{}")).status)
    }

    private companion object {
        /** A module with a test that passes and a test that fails, and prints. */
        const val TESTED = """package app

default allow := false

allow if "admin" in input.user.roles

test_admin_is_allowed if {
	allow with input as {"user": {"roles": ["admin"]}}
}

test_dev_is_allowed if {
	print("roles:", ["dev"])
	allow with input as {"user": {"roles": ["dev"]}}
}
"""
    }
}
