package rego4k.demo.verifications

import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.webdriver.datastar.DatastarWebDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import rego4k.demo.Demo
import rego4k.encodings.JsonReader
import rego4k.values.Obj
import java.net.URI

/**
 * The page of the signed decisions offers a signed decision with the hashes only, or with the values of the input and the
 * policy source. The demo never includes the data, and the page says why.
 */
class SignedDecisionValuesTest {
    private val demo = Demo()

    private val driver: DatastarWebDriver = DatastarWebDriver({ request: Request ->
        // A browser resolves a relative URL against the URL of the page, as this does.
        demo(if (request.uri.path.startsWith("/")) request else request.uri(request.uri.path(URI(driver.currentUrl).resolve(request.uri.path).path)))
    })

    private fun text(id: String) = driver.findElement(By.id(id)).text

    /** The predicate of the signed decision that the page shows. */
    private fun predicate() = (JsonReader.parse(text("result")) as Obj)["predicate"] as Obj

    /** Opens the page of the signed decisions from the navigation, as a user does. */
    private fun openSignedDecisions() {
        driver.get("/")
        driver.findElements(By.cssSelector("#navigation a")).single { it.text == "Decisions" }.click()
        driver.findElement(By.linkText("Signed")).click()
    }

    @Test
    fun `at first the page chooses the hashes only, and says why the demo never includes the data`() {
        openSignedDecisions()
        assertEquals("true", driver.findElement(By.id("values-hashes")).getAttribute("checked"))
        assertEquals(null, driver.findElement(By.id("values-included")).getAttribute("checked"))
        assertTrue(text("values-note").contains("It does not allow the data")) { text("values-note") }
        assertTrue(text("values-note").contains("dangerouslyAllowDataInAttestations")) { text("values-note") }
        driver.findElement(By.id("decide")).click()
        assertEquals(null, predicate()["input"])
        assertEquals(null, (predicate()["data"] as Obj)["value"])
        assertEquals(null, ((predicate()["policy"] as Obj)["source"] as Obj)["files"])
    }

    @Test
    fun `with values, the signed decision holds the input and the policy source, and it verifies`() {
        openSignedDecisions()
        driver.findElement(By.id("values-included")).click()
        driver.findElement(By.id("decide")).click()
        assertTrue(text("decision").contains("?include=input,policy")) { text("decision") }
        assertEquals(JsonReader.parse(text("input")), (predicate()["input"] as Obj)["value"])
        assertEquals(null, (predicate()["data"] as Obj)["value"])
        val files = ((predicate()["policy"] as Obj)["source"] as Obj)["files"] as Obj
        assertTrue(files.entries.isNotEmpty())
        driver.findElement(By.id("verify")).click()
        assertTrue(text("verification-result").startsWith("Valid:")) { text("verification-result") }
        assertTrue(text("verification-facts").contains("input, policy")) { text("verification-facts") }

        driver.findElement(By.id("values-hashes")).click()
        driver.findElement(By.id("decide")).click()
        assertEquals(null, predicate()["input"])
        driver.findElement(By.id("verify")).click()
        assertTrue(text("verification-facts").contains("none: hashes only")) { text("verification-facts") }
    }

    @Test
    fun `the server of the demo refuses a request for the data`() {
        val response = demo(Request(POST, "/bundles/default/v1/signed/data/httpapi/authz/decision?include=data").body("""{"input": {}}"""))
        assertEquals(BAD_REQUEST, response.status)
        assertTrue(response.bodyString().contains("the server does not include data in a signed decision")) { response.bodyString() }
    }
}
