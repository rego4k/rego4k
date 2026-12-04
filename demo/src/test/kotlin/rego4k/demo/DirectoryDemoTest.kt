package rego4k.demo

import org.http4k.core.Request
import org.http4k.webdriver.datastar.DatastarWebDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.openqa.selenium.By
import rego4k.demo.directories.DemoDirectory
import rego4k.demo.directories.payments
import rego4k.demo.directories.write
import rego4k.demo.directories.writeArchive
import java.net.URI
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.readText

/** The demo on a directory of bundles in the Datastar web driver: a user edits and saves files, and makes bundles and examples. */
class DirectoryDemoTest {
    @TempDir
    lateinit var root: Path

    private val demo by lazy {
        root.payments().writeArchive("bundles/legacy/bundle.tar.gz", "/legacy/policy.rego" to "package legacy\n\nallow := true\n")
        Demo(DemoDirectory(root, writable = true))
    }

    private val driver: DatastarWebDriver by lazy {
        DatastarWebDriver({ request: Request ->
            // A browser resolves a relative URL against the URL of the page, as this does (see DemoTest).
            demo(if (request.uri.path.startsWith("/")) request else request.uri(request.uri.path(URI(driver.currentUrl).resolve(request.uri.path).path)))
        })
    }

    private fun text(id: String) = driver.findElement(By.id(id)).text

    private fun type(id: String, text: String) = driver.findElement(By.id(id)).run { clear(); sendKeys(text) }

    private val policy: Path get() = root.resolve("bundles/payments/rego/payments/policy.rego")

    /** The new text of the policy. It has no newline at the end, because the driver removes it from a `textarea`. */
    private val edited = "package payments\n\nallow if input.amount < 2 * data.payments.limit"

    @Test
    fun `an edit in the debugger is saved to its file, and the page of the policy shows it`() {
        driver.get("/debugger/?bundle=payments")
        assertEquals("payments/policy.rego", driver.findElement(By.id("file-name")).text)
        type("editor", edited)
        driver.findElement(By.id("save")).click()
        assertEquals("Saved rego/payments/policy.rego.", text("status"))
        assertEquals(edited, policy.readText())
        driver.get("/policies/payments")
        assertTrue(text("code").contains("2 * data.payments.limit")) { text("code") }
    }

    @Test
    fun `the debugger does not save a file that another editor changed, and it keeps the edit`() {
        driver.get("/debugger/?bundle=payments")
        type("editor", edited)
        root.write("bundles/payments/rego/payments/policy.rego" to "package payments\n\nallow := false\n")
        driver.findElement(By.id("save")).click()
        assertTrue(text("status").startsWith("rego/payments/policy.rego changed on the disk since the page read it.")) { text("status") }
        assertEquals("package payments\n\nallow := false\n", policy.readText())
        assertEquals(edited, text("editor"))
    }

    @Test
    fun `the debugger adds, renames and deletes files, and Save changes them on the disk`() {
        driver.get("/policies/payments")
        driver.findElement(By.id("open-debugger")).click()
        assertEquals("payments/policy.rego", driver.findElement(By.id("path")).getAttribute("value"))
        type("path", "payments/rules/policy.rego")
        driver.findElement(By.id("rename-file")).click()
        assertEquals("Renamed payments/policy.rego to payments/rules/policy.rego. Save writes the change to the bundle.", text("status"))
        type("path", "payments/fees.rego")
        driver.findElement(By.id("add-file")).click()
        assertEquals("package payments", text("editor").trim())
        driver.findElements(By.cssSelector("#explorer li.file")).single { it.text == "small.input.json" }.click()
        driver.findElement(By.id("delete-file")).click()
        assertTrue(root.resolve("bundles/payments/examples/small.json").exists())

        driver.findElement(By.id("save")).click()
        assertEquals("Saved rego/payments/rules/policy.rego, rego/payments/fees.rego. Deleted rego/payments/policy.rego, examples/small.json.", text("status"))
        assertEquals("package payments\n", root.resolve("bundles/payments/rego/payments/fees.rego").readText())
        assertTrue(root.resolve("bundles/payments/rego/payments/rules/policy.rego").readText().contains("data.payments.limit"))
        assertFalse(policy.exists())
        assertFalse(root.resolve("bundles/payments/examples/small.json").exists())
    }

    @Test
    fun `a path that is not inside the bundle is an error in the debugger, and no file changes`() {
        driver.get("/debugger/?bundle=payments")
        type("path", "../escape.rego")
        driver.findElement(By.id("add-file")).click()
        assertEquals("The path ../escape.rego is not inside the bundle. A name in a path cannot be empty, . or ..", text("status"))
        assertEquals("No file changed.", driver.findElement(By.id("save")).run { click(); text("status") })
    }

    @Test
    fun `a built bundle is read-only in the debugger, and the page tells why`() {
        driver.get("/debugger/?bundle=legacy")
        assertTrue(text("read-only").startsWith("The bundle is bundle.tar.gz, and the demo cannot change it.")) { text("read-only") }
        assertTrue(driver.findElements(By.id("save")).isEmpty())
        assertEquals(listOf("New", "Rename"), driver.findElements(By.cssSelector(".tree-actions button")).map { it.text })
    }

    @Test
    fun `the list of the policies makes a new bundle, which opens with its example`() {
        driver.get("/")
        assertEquals(listOf("legacy", "Payments"), driver.findElements(By.cssSelector("#policies li a")).map { it.text })
        type("new-bundle", "card-fees")
        driver.findElement(By.id("create-bundle")).click()
        assertEquals("Made the bundle card-fees.", text("bundle-status"))
        driver.findElement(By.linkText("card-fees")).click()
        assertEquals("card-fees", text("title"))
        assertEquals(listOf("example"), driver.findElements(By.cssSelector("#example .examples button")).map { it.text })
        assertTrue(root.resolve("bundles/card-fees/rego/policy.rego").readText().startsWith("package card_fees"))
    }

    @Test
    fun `a name that is not safe does not make a bundle`() {
        driver.get("/")
        type("new-bundle", "../escape")
        driver.findElement(By.id("create-bundle")).click()
        assertTrue(text("bundle-status").startsWith("The name '../escape' is not")) { text("bundle-status") }
        assertEquals(listOf("legacy", "Payments"), driver.findElements(By.cssSelector("#policies li a")).map { it.text })
    }

    @Test
    fun `the page of the decisions escapes the HTML of a description, and keeps only its safe links`() {
        root.write("bundles/payments/examples/small.md" to "A **small** payment. <script>alert(1)</script> [Run](javascript:alert(1)) [Docs](https://rego4k.dev)\n")
        driver.get("/policies/payments")
        driver.findElement(By.id("decide")).click()
        assertEquals("A small payment. <script>alert(1)</script> Run Docs", driver.findElement(By.cssSelector("#example-description .markdown")).text)
        assertEquals(emptyList<String>(), driver.findElements(By.cssSelector("#example-description script")).map { it.text })
        val links = driver.findElements(By.cssSelector("#example-description a")).map { it.getDomAttribute("href").orEmpty() }
        assertEquals(listOf("", "https://rego4k.dev"), links)
    }

    @Test
    fun `the page of the decisions saves the input as a new example`() {
        driver.get("/policies/payments/decisions")
        type("input", """{"amount": 500}""")
        type("new-example", "large")
        driver.findElement(By.id("save-example")).click()
        assertEquals("Saved examples/large.json.", text("example-status"))
        assertEquals("""{"amount": 500}""", root.resolve("bundles/payments/examples/large.json").readText())
        assertEquals(listOf("large.input.json", "small.input.json"), driver.findElements(By.cssSelector("#explorer li.file")).map { it.text })
    }
}
