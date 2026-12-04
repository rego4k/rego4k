package rego4k.debugger.pages

import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Status.Companion.NOT_FOUND
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.debugger.catalogs.CatalogBundle
import rego4k.debugger.catalogs.FileChange
import rego4k.debugger.catalogs.SaveException
import rego4k.debugger.catalogs.WritableCatalog
import rego4k.debugger.signals.SourceFile
import rego4k.debugger.server.Debugger
import rego4k.stdlib.stdlib
import rego4k.re2.Re2Engine

/** The page with a catalog of bundles: it opens a bundle, and picks an example input. */
class CatalogTest {
    private val billing = listOf(
        SourceFile("billing/policy.rego", "package billing\n\nallow if input.amount < data.billing.limit\n"),
        SourceFile(
            "billing/policy_test.rego",
            "package billing\n\ntest_small if allow with input as {\"amount\": 5}\n\ntest_large if not allow with input as {\"amount\": 500}\n",
        ),
        SourceFile("billing/data.json", """{"limit": 100}"""),
        SourceFile("billing/examples/huge.input.json", """{"amount": 1000000}"""),
    )

    /** The files of the bundle `billing` in the catalog. A save changes them, and a test changes them as another editor does. */
    private val saved = billing.toMutableList()

    /** A catalog that saves the files of `billing` in [saved]. The bundle `empty` is read-only. */
    private val catalog = object : WritableCatalog {
        override fun bundles() = listOf(CatalogBundle("billing", "7", "6c1f4a2b9d0e11aa"), CatalogBundle("empty", null, "00"))

        override fun files(name: String) = when (name) {
            "billing" -> saved.toList()
            "empty" -> emptyList()
            else -> null
        }

        override fun readOnly(name: String) = if (name == "empty") "The bundle empty is read-only." else null

        override fun save(name: String, changes: List<FileChange>): String {
            for (change in changes) {
                val now = saved.firstOrNull { it.name == change.name }
                if (now?.hash != change.read) throw SaveException("${change.name} changed since the page read it.")
            }
            for (change in changes) {
                saved.removeIf { it.name == change.name }
                if (change is FileChange.Write) saved += change.file
            }
            val (written, deleted) = changes.partition { it is FileChange.Write }
            return listOfNotNull(
                "Saved ${written.joinToString(" and ") { it.name }}.".takeIf { written.isNotEmpty() },
                "Deleted ${deleted.joinToString(" and ") { it.name }}.".takeIf { deleted.isNotEmpty() },
            ).joinToString(" ")
        }
    }

    private val debugger = Debugger(Rego(Builtins.Pure.stdlib(Re2Engine), cache = RegoCache()), catalog = catalog)
    private val page = DebuggerPage(debugger)

    @Test
    fun `the page shows the catalog, and opens a bundle with its tree, a query and the first example input`() {
        // The first view shows the tab of the bundles, and no bundle is open.
        assertEquals(listOf("Bundles"), page.shown(".panel-bar .tab.chosen"))
        assertEquals(listOf("billing76c1f4a2b9d0e", "empty00"), page.shown("#catalog li").map { it.replace(" ", "") })
        assertEquals(emptyList<String>(), page.shown("#explorer li"))
        open("billing")
        // A bundle opens in the tab of the files.
        assertEquals(listOf("Files"), page.shown(".panel-bar .tab.chosen"))
        assertEquals(emptyList<String>(), page.shown("#catalog li"))
        assertEquals(listOf("billing", "examples", "huge.input.json", "data.json", "policy.rego", "policy_test.rego"), page.shown("#explorer li"))
        assertEquals(listOf("billing", "examples", "huge.input.json", "data.json", "policy.rego", "policy_test.rego"), page.texts("#explorer li"))
        assertEquals("billing", page.texts("#catalog .opened .name").single())
        assertEquals("data.billing", page.text("query"))
        assertEquals("{\n  \"amount\": 5\n}", page.text("input"))
        assertEquals(listOf("test_small", "test_large", "huge", "Format"), page.texts("#examples button"))
    }

    @Test
    fun `a click on an example input copies it into the input, and the replay steps into the file of the rule`() {
        open("billing")
        example("test_large")
        assertEquals("{\n  \"amount\": 500\n}", page.text("input"))
        example("huge")
        assertEquals("{\n  \"amount\": 1000000\n}", page.text("input"))

        page.type("query", "x := data.billing.allow")
        page.click("start")
        page.clickUntil("step_into", "Enter data.billing.allow")
        assertEquals("policy.rego", page.texts("#explorer .focused").single())
        page.click("continue")
        assertTrue(page.status().startsWith("Done after")) { page.status() }
        assertTrue(page.text("result").contains("[]")) { page.text("result") }
    }

    @Test
    fun `the page of a bundle has the query and the input of the request, and a bundle that the catalog does not have gives 404`() {
        page.driver.get("/?bundle=billing&query=x%20%3A%3D%201&input=%7B%7D")
        assertEquals("x := 1", page.text("query"))
        assertEquals("{}", page.text("input"))
        assertEquals(NOT_FOUND, debugger(Request(GET, "/?bundle=payroll")).status)
    }

    @Test
    fun `Save writes the changed files to the catalog, and then no file changed`() {
        open("billing")
        page.type("editor", "\n# a comment")
        page.focus("data.json")
        page.click("save")
        assertEquals("Saved billing/policy.rego.", page.status())
        assertTrue(saved.single { it.name == "billing/policy.rego" }.text.endsWith("# a comment")) { saved.toString() }
        page.click("save")
        assertEquals("No file changed.", page.status())
        page.click("add-module")
        page.click("save")
        assertEquals("Saved module5.rego.", page.status())
        assertEquals("package app\n", saved.single { it.name == "module5.rego" }.text)
    }

    @Test
    fun `Save deletes a file that the user removed, and then no file changed`() {
        open("billing")
        page.focus("policy_test.rego")
        page.click("remove-file")
        page.click("save")
        assertEquals("Deleted billing/policy_test.rego.", page.status())
        assertEquals(listOf("billing/policy.rego", "billing/data.json", "billing/examples/huge.input.json"), saved.map { it.name })
        page.click("save")
        assertEquals("No file changed.", page.status())
    }

    @Test
    fun `Save does not write a file that changed since the page read it, and the page keeps the change`() {
        open("billing")
        page.type("editor", "\n# a comment")
        saved[0] = saved[0].copy(text = saved[0].text + "# another editor\n")
        page.click("save")
        assertEquals("billing/policy.rego changed since the page read it.", page.status())
        assertTrue(page.text("editor").endsWith("# a comment")) { page.text("editor") }
        assertTrue(saved[0].text.endsWith("# another editor\n")) { saved[0].text }
    }

    @Test
    fun `a read-only bundle has no Save, and the page tells why`() {
        assertTrue(page.texts("#save").isEmpty())
        open("empty")
        assertEquals("The bundle empty is read-only.", page.text("read-only"))
        assertTrue(page.texts("#save").isEmpty())
        open("billing")
        assertTrue(page.texts("#read-only").isEmpty())
        assertEquals(listOf("Save"), page.texts("#save"))
    }

    /** Clicks the tab of the bundles, then the bundle [name]. */
    private fun open(name: String) {
        page.click("tab-bundles")
        page.driver.findElements(By.cssSelector("#catalog li")).single { it.text.startsWith(name) }.click()
    }

    private fun example(name: String) = page.driver.findElements(By.cssSelector("#examples button")).single { it.text == name }.click()
}
