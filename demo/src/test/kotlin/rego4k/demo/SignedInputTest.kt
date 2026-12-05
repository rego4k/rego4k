package rego4k.demo

import org.http4k.core.Request
import org.http4k.webdriver.datastar.DatastarWebDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import rego4k.encodings.JsonReader
import rego4k.server.signing.inputs.SignedInputs
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.signer.InputSigner
import rego4k.signing.signer.SigningKey
import rego4k.signing.verifier.Key
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Trust
import java.io.File
import java.net.URI

/**
 * The page of the signed decisions of a demo with the key of an upstream, as `--upstream-key billing=tls-leaf.pem
 * --upstream-algorithm ES256` gives it. The key is a key of the tests of `rego4k-signing-verifier`.
 */
class SignedInputTest {
    private val certificates = "../modules/signing/verifier/src/test/kotlin/rego4k/signing/verifier/certificates"

    private fun certificate(name: String) = File("$certificates/$name").readText()

    private val upstreams = Trust.Keys(mapOf("billing" to Key(certificate("tls-leaf.pem"), SignatureAlgorithm.ES256)))

    /** The web driver of the [demo]. It resolves a relative URL against the URL of the page, as a browser does. */
    private class Browser(demo: Demo) {
        val driver: DatastarWebDriver = DatastarWebDriver({ request: Request ->
            demo(if (request.uri.path.startsWith("/")) request else request.uri(request.uri.path(URI(driver.currentUrl).resolve(request.uri.path).path)))
        })
    }

    private fun driver(demo: Demo) = Browser(demo).driver

    /** Opens the page of the signed decisions from the navigation of the list of the policies, as a user does. */
    private fun DatastarWebDriver.openSignedDecisions() {
        get("/")
        findElements(By.cssSelector("#navigation a")).single { it.text == "Decisions" }.click()
        findElement(By.linkText("Signed")).click()
        assertEquals("/policies/default/signed-decisions?example=alice-edits-a-report", currentUrl)
    }

    private fun DatastarWebDriver.text(id: String) = findElement(By.id(id)).text

    private fun DatastarWebDriver.statuses() = findElements(By.cssSelector("#decision .status")).map { it.text }

    @Test
    fun `without the keys of upstreams, the page has no field for a signed input`() {
        val driver = driver(Demo())
        driver.openSignedDecisions()
        assertTrue(driver.findElements(By.id("signed-input")).isEmpty())
    }

    @Test
    fun `with the key of an upstream, the signed decision holds the signed input of the field, and an empty field is no signed input`() {
        val driver = driver(Demo(signedInputs = SignedInputs(upstreams, required = false)))
        driver.openSignedDecisions()
        val field = driver.findElement(By.id("signed-input"))
        assertEquals("", field.getAttribute("value"))

        // An empty field: the server signs a decision with no signed input.
        driver.findElement(By.id("decide")).click()
        assertEquals(listOf("200 OK"), driver.statuses())
        assertFalse(driver.text("result").contains("signedInput")) { driver.text("result") }

        // The envelope of the upstream for the input on the page.
        val input = JsonReader.parse(driver.text("input"))
        val upstream = InputSigner(SigningKey("billing", Key(certificate("tls-leaf.key"), SignatureAlgorithm.ES256), null))
        val envelope = upstream.sign(Query.Entrypoint("httpapi/authz/decision"), input)
        driver.findElement(By.id("signed-input")).run { clear(); sendKeys(envelope) }
        driver.findElement(By.id("decide")).click()
        assertEquals(listOf("200 OK"), driver.statuses())
        assertTrue(driver.text("result").contains("\"signedInput\"")) { driver.text("result") }

        // An envelope that is not valid: the signed decisions refuse it.
        driver.findElement(By.id("signed-input")).run { clear(); sendKeys("""{"payload": "", "payloadType": "", "signatures": []}""") }
        driver.findElement(By.id("decide")).click()
        assertEquals(listOf("400 Bad Request"), driver.statuses())
        assertTrue(driver.text("decision").contains("the signed input is not valid")) { driver.text("decision") }
    }
}
