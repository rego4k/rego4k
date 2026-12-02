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
import rego4k.debugger.catalogs.BundleCatalog
import rego4k.debugger.catalogs.CatalogBundle
import rego4k.debugger.signals.SourceFile
import rego4k.debugger.server.Debugger
import rego4k.stdlib.stdlib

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

    private val catalog = object : BundleCatalog {
        override fun bundles() = listOf(CatalogBundle("billing", "7", "6c1f4a2b9d0e11aa"), CatalogBundle("empty", null, "00"))

        override fun files(name: String) = when (name) {
            "billing" -> billing
            "empty" -> emptyList()
            else -> null
        }
    }

    private val debugger = Debugger(Rego(Builtins.stdlib, cache = RegoCache()), catalog = catalog)
    private val page = DebuggerPage(debugger)

    @Test
    fun `the page shows the catalog, and opens a bundle with its tree, a query and the first example input`() {
        assertEquals(listOf("billing76c1f4a2b9d0e", "empty00"), page.texts("#catalog li").map { it.replace(" ", "") })
        open("billing")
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
        page.clickUntil("step_into", "Enter rule billing/policy.rego")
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

    private fun open(name: String) = page.driver.findElements(By.cssSelector("#catalog li")).single { it.text.startsWith(name) }.click()

    private fun example(name: String) = page.driver.findElements(By.cssSelector("#examples button")).single { it.text == name }.click()
}
