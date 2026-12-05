package rego4k.demo.pages.decisions

import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.SEE_OTHER
import org.http4k.webdriver.datastar.DatastarWebDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import rego4k.demo.Demo

/** The unsigned decisions and the signed decisions have a page each. A user moves between them with the bundle and the example. */
class DecisionKindTest {
    private val demo = Demo()
    private val driver = DatastarWebDriver(demo)

    private fun text(id: String) = driver.findElement(By.id(id)).text

    /** The controls and the parts of only one kind of decision that the page has. */
    private fun controls() = listOf("pure", "values-choice", "verify").filter { driver.findElements(By.id(it)).isNotEmpty() }

    /** The label of the current link of the choice of the kind. */
    private fun kind() = driver.findElement(By.cssSelector("#kind-choice a[aria-current=page]")).text

    private fun open(kind: String) = driver.findElement(By.id("kind-choice")).findElement(By.linkText(kind)).click()

    private fun example() = driver.findElement(By.cssSelector("#example-description h2")).text

    private fun choose(example: String) = driver.findElements(By.cssSelector("#explorer li.file")).single { it.text == "$example.input.json" }.click()

    @Test
    fun `the first view of each page has only the controls of its kind of decision`() {
        driver.get("/")
        driver.findElements(By.cssSelector("#navigation a")).single { it.text == "Decisions" }.click()
        assertEquals("Unsigned decisions: RBAC for an HTTP API - rego4k demo", driver.title)
        assertEquals("Unsigned", kind())
        assertEquals(listOf("pure"), controls())

        open("Signed")
        assertEquals("Signed decisions: RBAC for an HTTP API - rego4k demo", driver.title)
        assertEquals("Signed", kind())
        assertEquals(listOf("values-choice"), controls())
        assertTrue(text("decision").contains("Click Decide")) { text("decision") }
    }

    @Test
    fun `each page shows only its own decision`() {
        driver.get("/decisions")
        driver.findElement(By.id("decide")).click()
        assertEquals(listOf("The decision"), driver.findElements(By.cssSelector("#decision h2")).map { it.text })
        assertEquals(listOf("pure"), controls())

        open("Signed")
        driver.findElement(By.id("decide")).click()
        assertEquals(listOf("The signed decision"), driver.findElements(By.cssSelector("#decision h2")).map { it.text })
        assertTrue(text("result").contains("\"entrypoint\": \"httpapi/authz/decision\"")) { text("result") }
        assertTrue(text("result").contains("\"subject\": \"visitor\"")) { text("result") }
        driver.findElement(By.id("verify")).click()
        assertTrue(text("verification-result").startsWith("Valid:")) { text("verification-result") }
    }

    @Test
    fun `a move between the pages keeps the bundle and the example that the user chose`() {
        driver.get("/decisions")
        driver.findElement(By.cssSelector("#bundle-choice summary")).click()
        driver.findElement(By.id("bundle-kubernetes")).click()
        choose("privileged-pod-from-docker-hub")
        val input = text("input")
        open("Signed")
        assertEquals("/policies/kubernetes/signed-decisions?example=privileged-pod-from-docker-hub", driver.currentUrl)
        assertEquals("Example: privileged-pod-from-docker-hub", example())
        assertEquals(input, text("input"))

        choose("init-container-without-limit")
        open("Unsigned")
        assertEquals("/policies/kubernetes/decisions?example=init-container-without-limit", driver.currentUrl)
        assertEquals("Example: init-container-without-limit", example())
    }

    @Test
    fun `the choice of a bundle on the page of the signed decisions opens the signed decisions of the bundle`() {
        driver.get("/signed-decisions")
        driver.findElement(By.cssSelector("#bundle-choice summary")).click()
        driver.findElement(By.id("bundle-kubernetes")).click()
        assertEquals("/policies/kubernetes/signed-decisions", driver.currentUrl)
        assertEquals("Signed", kind())
    }

    @Test
    fun `the short path of the signed decisions opens the first bundle, or the bundle and the example of its parameters`() {
        fun location(path: String) = demo(Request(GET, path)).let { it.status to it.header("Location") }
        assertEquals(SEE_OTHER to "/policies/default/signed-decisions", location("/signed-decisions"))
        assertEquals(SEE_OTHER to "/policies/default/signed-decisions?example=unknown-user", location("/signed-decisions?bundle=default&example=unknown-user"))
        assertEquals(NOT_FOUND, demo(Request(GET, "/signed-decisions?bundle=payroll")).status)
    }
}
