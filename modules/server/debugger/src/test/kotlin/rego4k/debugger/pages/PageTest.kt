package rego4k.debugger.pages

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.debugger.INDEXED
import rego4k.debugger.MADE
import rego4k.debugger.POLICY
import rego4k.debugger.server.Debugger
import rego4k.stdlib.stdlib
import rego4k.re2.Re2Engine

/** The page of the debugger in `DatastarWebDriver` (see [DebuggerPage]). Each test steps through a policy with the buttons. */
class PageTest {
    private val page = DebuggerPage(Debugger(Rego(Builtins.Pure.stdlib(Re2Engine), cache = RegoCache())))

    @Test
    fun `the page edits the example, and a start pauses at the first step in the policy, with the query before it`() {
        assertEquals("Write a policy, an input and a query. Then click Debug.", page.status())
        assertEquals(listOf("app", "policy.rego", "data.json"), page.texts("#explorer li"))
        page.debug(POLICY, "x := data.app.allow")
        assertEquals("Paused at step 5: Enter data.app.allow", page.status())
        assertEquals("policy.rego", page.texts("#explorer .focused").single())
        assertEquals("5", page.texts("#code .current .number").single())
        page.clickUntil("step_back", "step 1:")
        assertEquals("Paused at step 1: Enter x = data.app.allow", page.status())
        assertEquals("Query", page.texts("#explorer .focused").single())
        assertFalse(page.enabled("step_back"))
        page.click("step_into")
        assertEquals("1", page.texts("#code .current .number").single())
        assertEquals("x := data.app.allow", page.texts("#code .mark").single())
    }

    @Test
    fun `a start of a query that reads no policy pauses at the first step of the query`() {
        page.debug(POLICY, "x := 1")
        assertEquals("Paused at step 1: Enter x = 1", page.status())
        assertEquals("Query", page.texts("#explorer .focused").single())
    }

    @Test
    fun `the edit mode shows the Debug button before the query, and a run shows the query as text with the step buttons`() {
        assertEquals(listOf("Debug"), page.texts(".source-bar button:not(.entrypoints-toggle)"))
        assertEquals("start", page.driver.findElements(By.cssSelector(".query > *")).first().getDomAttribute("id"))
        assertEquals(emptyList<String>(), page.texts(".query .label").filter { it == "Query" })
        assertEquals(1, page.texts(".query textarea").size)
        page.debug(POLICY, "x := data.app.allow")
        assertEquals(listOf("Step back", "Step into", "Step over", "Step out", "Continue", "Edit"), page.texts(".source-bar button:not(.entrypoints-toggle)"))
        assertEquals(0, page.texts(".query textarea").size)
        assertEquals("x := data.app.allow", page.text("query-text"))
        page.click("edit")
        assertEquals(listOf("Debug"), page.texts(".source-bar button:not(.entrypoints-toggle)"))
        assertEquals(1, page.texts(".query textarea").size)
    }

    @Test
    fun `the page pauses at a breakpoint, and shows the line, the bindings and the read in the input`() {
        page.debug(POLICY, "x := data.app.allow")
        page.focus("policy.rego")
        page.toggleBreakpoint(7)
        assertEquals(listOf("7"), page.texts("#code .breakpoint .number"))

        page.click("continue")
        assertEquals("7", page.texts("#code .current .number").single())
        assertEquals("data.admins", page.texts("#code .mark").single())
        assertEquals(listOf("role=\"dev\""), page.bindings())
        assertEquals("input[\"user\"][\"roles\"][0]", page.text("read"))
        assertEquals(listOf("0: \"dev\""), page.texts("#input-tree .hit"))

        page.clickUntil("step_into", "Read data.admins")
        assertEquals("data[\"admins\"]", page.text("read"))
        assertEquals(listOf("admins: [\"admin\"]", "0: \"admin\""), page.texts("#data-tree .hit"))
        // The step reads the data, so the tree shows the part that it reads.
        assertEquals(listOf("admins: [\"admin\"]"), page.shown("#data-tree .hit"))
    }

    @Test
    fun `the input marks the parts that the whole query reads`() {
        page.debug(POLICY, "x := data.app.allow")
        assertEquals(listOf("user", "roles", "0", "1"), page.texts("#input-tree .read").map { it.substringBefore(":") })
        assertEquals(listOf("items"), page.texts("#input-tree .row").filter { it.startsWith("items") }.map { it.substringBefore(":") })
    }

    @Test
    fun `the locals show each value on one line, and a click on a value shows its members`() {
        page.debug(POLICY, "x := {\"a\": [1, \"<b>\"]}")
        page.click("step_into")
        page.click("step_over")
        assertEquals(listOf("x={\"a\": [1, \"<b>\"]}"), page.bindings())
        assertEquals(listOf("x: {\"a\": [1, \"<b>\"]}"), page.shown("#bindings .row"))
        page.row("bindings", "x")
        assertEquals(listOf("x: {\"a\": [1, \"<b>\"]}", "a: [1, \"<b>\"]"), page.shown("#bindings .row"))
        page.row("bindings", "a")
        assertEquals(listOf("x: {\"a\": [1, \"<b>\"]}", "a: [1, \"<b>\"]", "0: 1", "1: \"<b>\""), page.shown("#bindings .row"))
        page.row("bindings", "x")
        assertEquals(listOf("x: {\"a\": [1, \"<b>\"]}"), page.shown("#bindings .row"))
    }

    @Test
    fun `step over runs a node, and step back goes back one step`() {
        page.debug(POLICY, "x := data.app.allow")
        page.clickUntil("step_back", "step 2:")
        assertEquals("Paused at step 2: Eval x = data.app.allow", page.status())
        page.click("step_over")
        assertEquals("Paused at step 24: Exit x = data.app.allow", page.status())
        page.click("step_back")
        assertTrue(page.status().startsWith("Paused at step 23:")) { page.status() }

    }

    @Test
    fun `step out pauses after the node that holds the step`() {
        page.debug(POLICY, "x := data.app.allow")
        page.clickUntil("step_into", "Eval internal.member_2")
        page.click("step_out")
        assertTrue(page.status().contains("Exit data.app.allow early")) { page.status() }
    }

    @Test
    fun `the output document grows, and the result shows at the end`() {
        page.debug(POLICY, "x := data.app")
        page.clickUntil("step_back", "step 2:")
        page.click("step_over")
        assertTrue(page.texts("#output-tree .changed").isNotEmpty()) { "the last value of the output document has no highlight" }

        page.click("continue")
        assertTrue(page.status().startsWith("Done after")) { page.status() }
        assertEquals(listOf("deny: [\"item b costs too much\"]", "0: \"item b costs too much\""), page.texts("#output-tree .changed"))
        assertTrue(page.text("result").contains("\"allow\": true")) { page.text("result") }
        assertFalse(page.enabled("step_into"))
    }

    @Test
    fun `the panels of a replay show only in a replay`() {
        val panels = listOf("step", "bindings", "input-tree", "output-tree", "data-tree", "result", "trace")
        assertEquals(emptyList<String>(), panels.filter { page.driver.findElements(By.id(it)).isNotEmpty() })
        page.debug(POLICY, "x := data.app.allow")
        assertEquals(panels, panels.filter { page.driver.findElements(By.id(it)).isNotEmpty() })
        page.click("edit")
        assertEquals(emptyList<String>(), panels.filter { page.driver.findElements(By.id(it)).isNotEmpty() })
        assertEquals("ide editing", page.driver.findElement(By.tagName("main")).getDomAttribute("class"))
    }

    @Test
    fun `after the last solution, a step goes to the end, and the trace has the search for more solutions`() {
        page.debug(POLICY, "x := data.app.allow")
        page.clickUntil("step_into", "Exit x = data.app.allow")
        page.click("step_into")
        assertTrue(page.status().matches(Regex("Done after \\d+ steps: 1 solution\\."))) { page.status() }
        assertTrue(page.text("result").contains("\"x\": true")) { page.text("result") }
        // The call stack shows the newest step first.
        val trace = page.frames()
        assertTrue(trace.indexOf("Exit x = data.app.allow") > trace.indexOf("Redo x = data.app.allow")) { trace.toString() }
        assertEquals(emptyList<String>(), trace.filter { it.startsWith("Fail") && "x = data.app.allow" in it })
        page.click("step_back")
        assertTrue(page.status().contains(": Exit x = data.app.allow")) { page.status() }
    }

    @Test
    fun `a click on a line of the trace shows its step everywhere`() {
        page.debug(POLICY, "x := data.app.allow")
        page.focus("policy.rego")
        page.toggleBreakpoint(7)
        while (page.status().startsWith("Paused")) page.click("continue")
        val frames = page.driver.findElements(By.cssSelector("#trace .frame"))
        frames[page.frames().indexOfLast { it.startsWith("Eval internal.member_2") }].click()
        assertTrue(page.status().contains("Eval internal.member_2(role, ")) { page.status() }
        assertEquals("policy.rego", page.texts("#explorer .focused").single())
        assertEquals("7", page.texts("#code .current .number").single())
        assertEquals(listOf("role=\"dev\""), page.bindings())
        assertEquals(page.texts("#trace .current").single(), page.texts("#trace .frame").first())
    }

    @Test
    fun `the debugger formats the JSON documents when it puts them in an editor, and with the Format button`() {
        assertTrue(page.text("input").startsWith("{\n  \"items\": [\n    {\n      \"id\": \"a\",")) { page.text("input") }
        page.type("input", """{"a":[1,2.50]}""")
        page.focus("data.json")
        assertEquals("""{"a":[1,2.50]}""", page.text("input"))
        page.click("format")
        assertEquals("{\n  \"a\": [\n    1,\n    2.50\n  ]\n}", page.text("input"))
        assertEquals("{\n  \"admins\": [\n    \"admin\"\n  ]\n}", page.text("editor"))

        page.type("input", """{"user":{"roles":["dev"]}}""")
        page.click("start")
        page.click("edit")
        assertEquals("{\n  \"user\": {\n    \"roles\": [\n      \"dev\"\n    ]\n  }\n}", page.text("input"))
        page.type("input", "{not json")
        page.click("format")
        assertEquals("{not json", page.text("input"))
    }

    @Test
    fun `the bindings show the names of the source, and the vars of the compiler only on request`() {
        page.debug(POLICY, "x := data.app.deny")
        while (page.driver.findElements(By.id("generated-vars")).isEmpty()) page.click("step_into")
        assertTrue(page.bindings().none { it.startsWith("$") }) { page.bindings().toString() }
        assertTrue(page.text("generated-vars").startsWith("Show ")) { page.text("generated-vars") }
        page.click("generated-vars")
        assertTrue(page.bindings().any { it.startsWith("$") }) { page.bindings().toString() }
        assertEquals("Hide the vars of the compiler", page.text("generated-vars"))
    }

    @Test
    fun `edit goes back to the editors with the sources`() {
        page.debug(POLICY, "x := data.app.allow")
        page.click("edit")
        assertEquals("Write a policy, an input and a query. Then click Debug.", page.status())
        assertTrue(page.text("editor").contains("default allow := false")) { page.text("editor") }
        assertEquals(listOf("app", "policy.rego", "data.json"), page.texts("#explorer li"))
    }

    @Test
    fun `the page shows the error of a module that does not parse`() {
        page.debug("package app\nallow if {", "data.app.allow")
        assertTrue(page.status().contains("rego_parse_error")) { page.status() }
        assertEquals("status error", page.driver.findElement(By.id("status")).getDomAttribute("class"))
    }

    @Test
    fun `the code view marks the rules that the rule index skips`() {
        page.debug(INDEXED, "x := data.app.allow")
        page.clickUntil("step_back", "Index data.app.allow")
        assertEquals(listOf("4"), page.texts("#code .skipped .number"))
        assertEquals(listOf("skipped by the rule index"), page.texts("#code .skipped .note"))
    }

    @Test
    fun `the input shows the part of a value that the policy made`() {
        page.debug(MADE, "x := data.app.merged")
        page.clickUntil("step_into", "Read m.roles[0]")
        assertEquals("m[\"roles\"][0]: a value that the policy made, from input[\"user\"][\"roles\"][0]", page.text("read"))
        assertEquals(listOf("0: \"dev\""), page.texts("#input-tree .hit"))
    }

    @Test
    fun `the editors colour the module, the query and the documents, and mark a parse error`() {
        page.write("package app\n\n# a rule\nallow if input.n > 1\n", "data.app.allow")
        page.focus("policy.rego")
        assertEquals(listOf("package", "if"), page.texts("#colours-editor .tok-keyword"))
        assertEquals(listOf("# a rule"), page.texts("#colours-editor .tok-comment"))
        assertEquals(listOf("1"), page.texts("#colours-editor .tok-number"))
        assertEquals(listOf("data", "app", "allow"), page.texts("#colours-query .tok-var"))
        assertTrue(page.texts("#colours-input .tok-string").contains("\"user\"")) { page.texts("#colours-input .tok-string").toString() }
        assertEquals(emptyList<String>(), page.texts("#errors-editor .text-error"))

        page.type("editor", "package app\n\nallow if {\n")
        page.focus("policy.rego")
        assertEquals(1, page.texts("#colours-editor .tok-error").size)
        assertTrue(page.text("errors-editor").contains("rego_parse_error")) { page.text("errors-editor") }
    }

    @Test
    fun `the code view colours the source, and keeps the mark of the step and the breakpoints`() {
        page.debug(POLICY, "x := data.app.allow")
        page.focus("policy.rego")
        page.toggleBreakpoint(7)
        page.click("continue")
        assertEquals(listOf("package", "default", "false", "if", "some", "in", "in", "contains"), page.texts("#code .tok-keyword").take(8))
        assertEquals("data.admins", page.texts("#code .mark").single())
        assertEquals(listOf("data", ".", "admins"), page.texts("#code .mark span"))
        assertEquals(listOf("7"), page.texts("#code .breakpoint .number"))
        assertEquals(listOf("\"item %s costs too much\""), page.texts("#code .tok-string"))
    }

    @Test
    fun `the page steps through a policy that the editor changed`() {
        page.write(POLICY.replace("role in data.admins", "role == \"dev\""), "x := data.app.allow")
        page.focus("policy.rego")
        page.click("start")
        page.clickUntil("step_into", "Eval role = \"dev\"")
        assertEquals("role == \"dev\"", page.texts("#code .mark").single())
    }

    @Test
    fun `the explorer shows the packages as folders, and the step goes into the file of the step`() {
        page.write(POLICY.replace("role in data.admins", "data.lib.admin(role)"), "x := data.app.allow")
        page.type("path", "lib/admins.rego")
        page.click("add-file")
        assertEquals(listOf("app", "policy.rego", "lib", "admins.rego", "data.json"), page.texts("#explorer li"))
        page.type("editor", "package lib\n\nadmin(role) if role in data.admins\n")
        page.focus("policy.rego")
        assertEquals(listOf("app", "policy.rego", "lib", "admins.rego", "data.json"), page.texts("#explorer li"))

        page.folder("lib")
        assertEquals(listOf("app", "policy.rego", "lib", "data.json"), page.texts("#explorer li"))
        page.click("start")
        assertEquals(listOf("Query", "app", "policy.rego", "lib", "data.json"), page.texts("#explorer li"))
        page.clickUntil("step_into", "Enter data.lib.admin")
        assertEquals("admins.rego", page.texts("#explorer .focused").single())
        assertEquals(listOf("Query", "app", "policy.rego", "lib", "admins.rego", "data.json"), page.texts("#explorer li"))
        assertEquals("3", page.texts("#code .current .number").single())

        page.focus("data.json")
        assertEquals(listOf("\"admins\"", "\"admin\""), page.texts("#code .tok-string"))
        page.click("continue")
        assertTrue(page.text("result").contains("\"x\": true")) { page.text("result") }
    }

    @Test
    fun `a data file in a folder is data at the path of the folder`() {
        page.write(POLICY, "x := data.billing.limit")
        page.type("path", "billing/data.json")
        page.click("add-file")
        page.type("editor", "{\"limit\": 100}")
        page.click("start")
        assertEquals(listOf("Query", "app", "policy.rego", "billing", "data.json", "data.json"), page.texts("#explorer li"))
        page.click("continue")
        assertTrue(page.text("result").contains("\"x\": 100")) { page.text("result") }
    }
}
