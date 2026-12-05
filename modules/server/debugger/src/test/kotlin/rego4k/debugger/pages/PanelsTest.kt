package rego4k.debugger.pages

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.debugger.server.Debugger
import rego4k.stdlib.stdlib
import rego4k.re2.Re2Engine

/**
 * The panels of the page as in an IDE, in `DatastarWebDriver` (see [DebuggerPage]): the explorer panel that closes,
 * the variables as trees, the call stack and the breakpoints. A user opens and closes the sections and the trees in
 * the browser, and a step keeps them as the user left them.
 */
class PanelsTest {
    private val page = DebuggerPage(Debugger(Rego(Builtins.Pure.stdlib(Re2Engine), cache = RegoCache())))

    @Test
    fun `the first view edits the example, with the panel of the files open and no panels of a replay`() {
        assertEquals("Write a policy, an input and a query. Then click Debug.", page.status())
        assertEquals(listOf("Files"), page.shown(".panel-bar .tab"))
        assertEquals(listOf("app", "policy.rego", "data.json"), page.shown("#explorer li"))
        assertEquals(listOf("Debug"), page.shown(".source-bar button:not(.entrypoints-toggle)"))
        assertTrue(page.driver.findElements(By.id("panels")).isEmpty())
    }

    @Test
    fun `the button of the explorer closes the panel, and the panel stays closed in a replay until the user opens it`() {
        page.click("toggle-explorer")
        assertFalse(page.shows("explorer"))
        assertTrue("explorer-closed" in mainClasses()) { mainClasses() }
        page.click("start")
        assertFalse(page.shows("explorer"))
        page.click("toggle-explorer")
        assertTrue(page.shows("explorer"))
        assertFalse("explorer-closed" in mainClasses()) { mainClasses() }
    }

    @Test
    fun `a replay shows the sections of the variables, the call stack and the breakpoints, and a click closes a section`() {
        page.click("start")
        assertEquals(listOf("Variables", "Call stack", "Breakpoints"), page.shown(".section-title .name"))
        assertEquals(listOf("Locals", "Input", "Data", "Output document", "Result"), page.shown(".scope-title"))
        assertTrue(page.shows("bindings"))
        page.click("variables-section")
        assertFalse(page.shows("bindings"))
        page.click("step_into")
        assertFalse(page.shows("bindings"))
        page.click("variables-section")
        assertTrue(page.shows("bindings"))
    }

    @Test
    fun `a step adds a frame to the call stack and changes the locals, and the step buttons have their names in their titles`() {
        page.click("start")
        assertEquals("Enter data.app.allow", page.frames().first())
        assertEquals("5", page.texts("#trace .current .number").single())
        assertEquals(listOf("policy.rego:5"), page.texts("#trace .current .location"))
        repeat(4) { page.click("step_back") }
        assertEquals(listOf("Enter data.app = _"), page.frames())
        assertEquals("1", page.texts("#trace .current .number").single())
        assertEquals(listOf("query:1"), page.texts("#trace .current .location"))
        assertEquals("Step into (F11)", page.driver.findElement(By.id("step_into")).getDomAttribute("title"))

        page.clickUntil("step_into", "Read input.user.roles")
        assertEquals("Read", page.texts("#trace .current .operation").single())
        assertTrue(page.frames().first().startsWith("Read input.user.roles")) { page.frames().toString() }
        assertEquals(listOf("policy.rego:6"), page.texts("#trace .current .location"))
        page.clickUntil("step_into", "Unify")
        assertEquals(listOf("role=\"dev\""), page.bindings())
    }

    @Test
    fun `the input is a tree that the user opens, a read opens the part that it reads, and a step keeps what the user opened`() {
        page.click("start")
        assertFalse(page.shows("input-tree"))
        page.click("input-tree-scope")
        assertEquals(listOf("items: [{\"id\": \"a\", \"price\": 5}, {\"id\": \"b\", \"price\": 500}]", "user: {\"roles\": [\"dev\", \"admin\"]}"), page.shown("#input-tree .row"))
        page.row("input-tree", "items")
        assertEquals(listOf("items", "0", "1", "user"), page.shown("#input-tree .row .key"))
        page.click("step_into")
        assertEquals(listOf("items", "0", "1", "user"), page.shown("#input-tree .row .key"))
        page.row("input-tree", "items")
        assertEquals(listOf("items", "user"), page.shown("#input-tree .row .key"))

        // The read of the first role opens the user and the roles, and marks the role.
        page.clickUntil("step_into", "Read input.user.roles")
        assertEquals(listOf("items", "user", "roles", "0", "1"), page.shown("#input-tree .row .key"))
        assertEquals(listOf("0: \"dev\""), page.shown("#input-tree .hit"))
        page.row("input-tree", "user")
        assertEquals(listOf("items", "user"), page.shown("#input-tree .row .key"))
    }

    @Test
    fun `a click on a line number adds a breakpoint to the list, and its button removes it`() {
        page.click("start")
        page.focus("policy.rego")
        assertEquals(listOf("Click a line number to set a breakpoint."), page.shown("#part-breakpoints .empty"))
        page.toggleBreakpoint(12)
        page.toggleBreakpoint(7)
        assertEquals(listOf("policy.rego:7", "policy.rego:12"), page.shown("#breakpoints .place"))

        page.focus("data.json")
        page.driver.findElements(By.cssSelector("#breakpoints .place"))[1].click()
        assertEquals("policy.rego", page.texts("#explorer .focused").single())
        page.driver.findElements(By.cssSelector("#breakpoints .remove"))[0].click()
        assertEquals(listOf("policy.rego:12"), page.shown("#breakpoints .place"))
        assertEquals(listOf("12"), page.texts("#code .breakpoint .number"))
        page.click("continue")
        assertEquals("12", page.texts("#code .current .number").single())
    }

    private fun mainClasses() = page.driver.findElement(By.tagName("main")).getDomAttribute("class").orEmpty()
}
