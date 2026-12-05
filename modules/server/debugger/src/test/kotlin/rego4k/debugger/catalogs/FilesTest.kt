package rego4k.debugger.catalogs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.debugger.POLICY
import rego4k.debugger.pages.DebuggerPage
import rego4k.debugger.server.Debugger
import rego4k.stdlib.stdlib
import rego4k.re2.Re2Engine

/**
 * The actions of the explorer on the files, in `DatastarWebDriver` (see [DebuggerPage]): a user writes a path, and
 * clicks **New**, **Rename** or **Delete**. A bundle of a [WritableCatalog] gets the changes when the user clicks
 * **Save**. On a bundle that the catalog cannot save, the changes stay on the page.
 */
class FilesTest {
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine), cache = RegoCache())
    private val catalog = MemoryCatalog()
    private val page = DebuggerPage(Debugger(rego, catalog = catalog))

    @Test
    fun `the first view has the path of the open file, and the actions New, Rename and Delete`() {
        assertEquals("policy.rego", path())
        assertEquals("policy.rego", page.text("file-name"))
        assertEquals(listOf("New", "Rename", "Delete"), page.texts(".tree-actions button"))
        assertEquals(listOf("app", "policy.rego", "data.json"), page.texts("#explorer li"))
    }

    @Test
    fun `New adds a file of the kind of its path, and opens it`() {
        page.type("path", "lib/new.rego")
        page.click("add-file")
        assertEquals("Added lib/new.rego.", page.status())
        assertEquals(listOf("app", "policy.rego", "lib", "new.rego", "data.json"), page.texts("#explorer li"))
        assertEquals("new.rego", page.texts("#explorer .focused").single())
        assertEquals("lib/new.rego", page.text("file-name"))
        // The path is a breadcrumb of its parts, and no part is a link.
        assertEquals(listOf("lib", "new.rego"), page.texts("#file-name .crumb"))
        assertEquals(emptyList<String>(), page.texts("#file-name a"))
        assertEquals("lib/new.rego", path())
        assertEquals("package lib", page.text("editor").trim())

        page.type("path", "billing/data.json")
        page.click("add-file")
        assertEquals(listOf("app", "policy.rego", "billing", "data.json", "lib", "new.rego", "data.json"), page.texts("#explorer li"))
        assertEquals("{}", page.text("editor"))

        page.type("path", "examples/admin.input.json")
        page.click("add-file")
        assertEquals(listOf("admin"), page.texts("#examples li"))
    }

    @Test
    fun `the description of an example input shows above its editor, with no row of its own, and the user adds and edits it there`() {
        open("billing")
        assertEquals(emptyList<String>(), page.texts("#file-description"))
        page.focus("huge.input.json")
        assertEquals(listOf("The example huge has no description."), page.texts("#file-description .label"))
        assertEquals("Add a description", page.text("edit-description"))
        page.click("edit-description")
        assertEquals("Added billing/examples/huge.md. Save writes the change to the bundle.", page.status())
        assertEquals("billing/examples/huge.md", page.text("file-name"))
        assertEquals(listOf("huge.input.json"), page.texts("#explorer .focused"))
        assertEquals(emptyList<String>(), page.texts("#explorer .description"))
        assertEquals(listOf("The description of the example huge, in Markdown"), page.texts("#file-description .label"))
        page.type("editor", "A **huge** amount. <script>alert(1)</script> [Run](javascript:alert(1))")
        page.click("show-example")
        assertEquals("billing/examples/huge.input.json", page.text("file-name"))
        assertEquals(listOf("A huge amount. <script>alert(1)</script> Run"), page.texts("#file-description .example-description"))
        assertEquals(listOf("huge"), page.texts("#file-description strong"))
        assertEquals(emptyList<String>(), page.texts("#file-description script"))
        assertEquals(listOf(""), page.driver.findElements(By.cssSelector("#file-description a")).map { it.getDomAttribute("href").orEmpty() })
        assertEquals("Edit the description", page.text("edit-description"))
        // The pane of the input shows the description of the chosen example too.
        page.driver.findElements(By.cssSelector("#examples li")).single { it.text == "huge" }.click()
        assertEquals("A huge amount. <script>alert(1)</script> Run", page.text("example-description"))
        page.click("edit-description")
        assertEquals("A **huge** amount. <script>alert(1)</script> [Run](javascript:alert(1))", page.text("editor"))
        page.click("show-example")
        page.click("save")
        assertEquals("A **huge** amount. <script>alert(1)</script> [Run](javascript:alert(1))", catalog.saved.single { it.name == "billing/examples/huge.md" }.text)
        // The description is not a module, so the replay compiles the modules without it.
        page.click("start")
        assertTrue(page.status().endsWith("Enter data.billing.allow")) { page.status() }
    }

    @Test
    fun `Rename and Delete of an example input rename and delete its description with it`() {
        open("billing")
        page.focus("huge.input.json")
        page.click("edit-description")
        page.type("editor", "A huge amount.")
        page.click("show-example")
        write("billing/examples/large.input.json")
        page.click("rename-file")
        assertEquals(
            "Renamed billing/examples/huge.input.json to billing/examples/large.input.json and its description to billing/examples/large.md. Save writes the change to the bundle.",
            page.status(),
        )
        assertEquals(listOf("large.input.json"), page.texts("#explorer .focused"))
        assertEquals(listOf("A huge amount."), page.texts("#file-description .example-description"))
        page.click("delete-file")
        assertEquals("Deleted billing/examples/large.input.json and its description billing/examples/large.md. Save writes the change to the bundle.", page.status())
        assertTrue(page.texts("#explorer .file").none { "large" in it || "huge" in it }) { page.texts("#explorer .file").toString() }
        page.click("save")
        assertEquals(listOf("billing/policy.rego", "billing/policy_test.rego", "billing/data.json"), catalog.saved.map { it.name })
    }

    @Test
    fun `a description with no example input has its own row, and no description above the editor`() {
        open("billing")
        write("billing/examples/notes.md")
        page.click("add-file")
        assertEquals(listOf("notes.md"), page.texts("#explorer .description"))
        assertEquals(listOf("notes.md"), page.texts("#explorer .focused"))
        assertEquals(emptyList<String>(), page.texts("#file-description"))
    }

    @Test
    fun `Rename gives the open file a new path, and its breakpoints move with it`() {
        page.debug(POLICY, "x := data.app.allow")
        page.focus("policy.rego")
        page.toggleBreakpoint(7)
        page.click("edit")
        assertEquals("policy.rego", path())
        page.type("path", "rules/policy.rego")
        page.click("rename-file")
        assertEquals("Renamed policy.rego to rules/policy.rego.", page.status())
        assertEquals("rules/policy.rego", page.text("file-name"))
        // A module is in the folder of its package, so the explorer does not change.
        assertEquals(listOf("app", "policy.rego", "data.json"), page.texts("#explorer li"))
        assertTrue(page.text("editor").startsWith("package app")) { page.text("editor") }

        page.click("start")
        assertEquals(listOf("rules/policy.rego:7"), page.texts("#breakpoints .place"))
        page.click("continue")
        assertEquals("7", page.texts("#code .current .number").single())
    }

    @Test
    fun `Delete deletes the open file and its breakpoints, and opens the next file`() {
        page.debug(POLICY, "x := data.admins")
        page.focus("policy.rego")
        page.toggleBreakpoint(7)
        page.click("edit")
        page.focus("policy.rego")
        page.click("delete-file")
        assertEquals("Deleted policy.rego.", page.status())
        assertEquals(listOf("data.json"), page.texts("#explorer li"))
        assertEquals("data.json", page.texts("#explorer .focused").single())
        assertEquals("data.json", path())
        assertTrue(page.text("editor").contains("\"admins\"")) { page.text("editor") }
        // The page keeps one file at least.
        assertEquals(listOf("New", "Rename"), page.texts(".tree-actions button"))

        page.click("start")
        assertEquals(emptyList<String>(), page.texts("#breakpoints .place"))
        page.click("continue")
        assertTrue(page.text("result").contains("\"admin\"")) { page.text("result") }
    }

    @Test
    fun `a path that is empty, outside the bundle, of a file that the bundle cannot read, or of a file that exists is an error`() {
        val errors = mapOf(
            "" to "Give the path of the file, for example lib/policy.rego.",
            "/lib/new.rego" to "The path /lib/new.rego starts with /. Give a path inside the bundle, for example lib/policy.rego.",
            "lib/../../new.rego" to "The path lib/../../new.rego is not inside the bundle. A name in a path cannot be empty, . or ..",
            "lib//new.rego" to "The path lib//new.rego is not inside the bundle. A name in a path cannot be empty, . or ..",
            "notes.txt" to "The bundle cannot read notes.txt. Give a module (.rego), a data file (data.json), an example input (examples/<name>.input.json) or its description (examples/<name>.md).",
            "data.json" to "The file data.json already exists.",
        )
        for ((path, error) in errors) {
            for (action in listOf("add-file", "rename-file")) {
                write(path)
                page.click(action)
                assertEquals(error, page.status(), "$action $path")
                assertTrue("error" in page.driver.findElement(By.id("status")).getDomAttribute("class").orEmpty()) { "$action $path" }
                // The page keeps the files and the path, so that the user can correct the path.
                assertEquals(listOf("app", "policy.rego", "data.json"), page.texts("#explorer li"))
                assertEquals(path, path())
                assertEquals("policy.rego", page.text("file-name"))
            }
        }
        write("policy.rego")
        page.click("rename-file")
        assertEquals("The file already has the path policy.rego.", page.status())
    }

    @Test
    fun `the changes go to a writable bundle when the user clicks Save`() {
        open("billing")
        assertEquals(listOf("New", "Rename", "Delete", "Save"), page.texts(".tree-actions button"))
        assertEquals("billing/policy.rego", path())
        page.type("path", "billing/rules/policy.rego")
        page.click("rename-file")
        assertEquals("Renamed billing/policy.rego to billing/rules/policy.rego. Save writes the change to the bundle.", page.status())
        page.focus("policy_test.rego")
        page.click("delete-file")
        page.type("path", "lib/new.rego")
        page.click("add-file")
        assertEquals(MemoryCatalog.BILLING, catalog.saved)

        page.click("save")
        assertEquals("Saved billing/rules/policy.rego and lib/new.rego. Deleted billing/policy.rego and billing/policy_test.rego.", page.status())
        assertEquals(listOf("billing/data.json", "billing/examples/huge.input.json", "billing/rules/policy.rego", "lib/new.rego"), catalog.saved.map { it.name })
        page.click("save")
        assertEquals("No file changed.", page.status())
    }

    @Test
    fun `a read-only bundle changes its files on the page, with no Save, and the page tells why`() {
        open("empty")
        assertEquals("The bundle empty is read-only.", page.text("read-only"))
        assertEquals(listOf("New"), page.texts(".tree-actions button"))
        page.type("path", "policy.rego")
        page.click("add-file")
        assertEquals("Added policy.rego.", page.status())
        assertEquals(listOf("policy", "policy.rego"), page.texts("#explorer li"))
        assertEquals(listOf("New", "Rename"), page.texts(".tree-actions button"))
    }

    @Test
    fun `a bundle of a catalog that cannot write changes its files on the page, with no Save and no note`() {
        val readOnly = DebuggerPage(Debugger(rego, catalog = object : BundleCatalog {
            override fun bundles() = listOf(CatalogBundle("billing", null, "00"))
            override fun files(name: String) = MemoryCatalog.BILLING
        }))
        readOnly.click("tab-bundles")
        readOnly.driver.findElements(By.cssSelector("#catalog li")).single().click()
        assertEquals(emptyList<String>(), readOnly.texts("#read-only"))
        assertEquals(listOf("New", "Rename", "Delete"), readOnly.texts(".tree-actions button"))
        readOnly.click("delete-file")
        assertEquals("Deleted billing/policy.rego.", readOnly.status())
        assertEquals("billing/policy_test.rego", readOnly.text("file-name"))
    }

    @Test
    fun `a replay has no actions on the files`() {
        page.debug(POLICY, "x := data.app.allow")
        assertEquals(emptyList<String>(), page.texts(".tree-actions button"))
        assertEquals(emptyList<String>(), page.texts("#path"))
    }

    /** The path in the field of the explorer. */
    private fun path(): String = page.driver.findElement(By.id("path")).getAttribute("value").orEmpty()

    /** Clears the field of the path, and writes the [path] in it, as a user does. */
    private fun write(path: String) = page.driver.findElement(By.id("path")).run {
        clear()
        if (path.isNotEmpty()) sendKeys(path)
    }

    /** Clicks the tab of the bundles, then the bundle [name]. */
    private fun open(name: String) {
        page.click("tab-bundles")
        page.driver.findElements(By.cssSelector("#catalog li")).single { it.text.startsWith(name) }.click()
    }
}
