package rego4k.demo

import org.http4k.core.Method.GET
import org.http4k.core.Request
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.http4k.webdriver.datastar.DatastarWebDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import java.io.File
import java.nio.file.Files

/** The pages of the demo in the Datastar web driver: a user browses the policies, chooses examples and opens the debugger. */
class DemoTest {
    private val demo = Demo(null)

    private val driver = DatastarWebDriver({ request: Request ->
        // The driver sends a relative URL as it is. Only the debugger uses relative URLs. A browser resolves them against
        // the URL of the page of the debugger, as this does.
        demo(if (request.uri.path.startsWith("/")) request else request.uri(request.uri.path("/debugger/${request.uri.path}")))
    })

    private fun text(id: String) = driver.findElement(By.id(id)).text

    private fun example(bundle: String, name: String) = File("src/main/kotlin/rego4k/demo/bundles/$bundle/examples/$name.input.json").readText().trim()

    @Test
    fun `the list shows each policy, and a click opens the page of the policy`() {
        driver.get("/")
        assertEquals("Policies - rego4k demo", driver.title)
        val titles = listOf("RBAC for an HTTP API", "Kubernetes admission", "Data filtering", "Change windows", "Expense approval with http.send")
        assertEquals(titles, driver.findElements(By.cssSelector("#policies li a")).map { it.text })
        driver.findElement(By.linkText("Kubernetes admission")).click()
        assertEquals("Kubernetes admission", text("title"))
    }

    private fun files() = driver.findElements(By.cssSelector("#explorer li.file"))

    @Test
    fun `the page of a policy shows its files and its examples, with the first example chosen`() {
        driver.get("/policies/kubernetes")
        val files = listOf("compliant-pod.input.json", "init-container-without-limit.input.json", "privileged-pod-from-docker-hub.input.json", "admission.rego", "data.json")
        assertEquals(files, files().map { it.text })
        assertEquals("admission.rego", driver.findElement(By.cssSelector("#explorer li.focused")).text)
        assertTrue(text("code").contains("package kubernetes.admission")) { text("code") }
        assertTrue(driver.findElements(By.cssSelector("#code .tok-keyword")).map { it.text }.contains("package"))
        assertTrue(driver.findElements(By.cssSelector("#input .tok-string")).isNotEmpty())
        val examples = listOf("compliant-pod", "init-container-without-limit", "privileged-pod-from-docker-hub")
        assertEquals(examples, driver.findElements(By.cssSelector("#example .examples button")).map { it.text })
        assertEquals(example("kubernetes", "compliant-pod"), text("input"))
    }

    @Test
    fun `a click on a file shows it in the code view`() {
        driver.get("/policies/kubernetes")
        files().first { it.text == "data.json" }.click()
        assertEquals("data.json", driver.findElement(By.cssSelector("#explorer li.focused")).text)
        assertTrue(text("code").contains("registry.example.com/")) { text("code") }
        assertTrue(driver.findElements(By.cssSelector("#code .tok-string")).map { it.text }.contains("\"registries\""))
    }

    @Test
    fun `a click on an example chooses it and shows its input`() {
        driver.get("/policies/kubernetes")
        driver.findElement(By.id("example-privileged-pod-from-docker-hub")).click()
        assertEquals(example("kubernetes", "privileged-pod-from-docker-hub"), text("input"))
        assertEquals("privileged-pod-from-docker-hub", driver.findElement(By.cssSelector("#example button.chosen")).text)
    }

    @Test
    fun `the debugger opens with the bundle, the decision and the example, in the navigation of the demo`() {
        driver.get("/policies/documents")
        driver.findElement(By.id("example-auditor")).click()
        driver.findElement(By.id("open-debugger")).click()
        assertEquals("Debugger - rego4k demo", driver.title)
        assertEquals(listOf("rego4k demo", "Policies", "Debugger", "OpenAPI", "LSP"), driver.findElements(By.cssSelector("#navigation a")).map { it.text })
        val files = driver.findElements(By.cssSelector("#explorer li.file")).map { it.text }
        assertTrue(files.containsAll(listOf("filter.rego", "data.json", "auditor.input.json"))) { files.toString() }
        assertEquals("decision := data.documents.filter.visible", text("query"))
        assertEquals(example("documents", "auditor"), text("input").trim())
        driver.findElement(By.id("start")).click()
        driver.findElement(By.id("continue")).click()
        assertTrue(text("result").contains("Architecture overview") && !text("result").contains("Salaries")) { text("result") }
    }

    @Test
    fun `the decision server decides the example and signs the decision`() {
        driver.get("/policies/default")
        driver.findElement(By.id("example-carol-deletes-a-user")).click()
        driver.findElement(By.id("decide")).click()
        assertTrue(text("result").contains("\"allow\": true")) { text("result") }
        assertTrue(driver.findElements(By.cssSelector("#result .tok-string")).map { it.text }.contains("\"allow\""))
        assertEquals(listOf("200 OK", "200 OK"), driver.findElements(By.cssSelector("#decision .status")).map { it.text })
        assertTrue(text("signed").contains("\"entrypoint\": \"httpapi/authz/decision\"")) { text("signed") }
        assertTrue(text("signed").contains("\"subject\": \"visitor\"")) { text("signed") }
    }

    @Test
    fun `a policy that calls http send asks the staff directory, and the server does not sign its decision`() {
        driver.get("/policies/expenses")
        driver.findElement(By.id("example-self-approval")).click()
        driver.findElement(By.id("decide")).click()
        assertTrue(text("result").contains("only erin, the manager of carol, can approve")) { text("result") }
        assertEquals(listOf("200 OK", "500 Internal Server Error"), driver.findElements(By.cssSelector("#decision .status")).map { it.text })
        assertTrue(text("signed").contains("the query called an impure builtin")) { text("signed") }
    }

    @Test
    fun `the navigation opens the OpenAPI descriptions of the server and of the debugger`() {
        driver.get("/")
        driver.findElement(By.linkText("OpenAPI")).click()
        assertEquals("OpenAPI - rego4k demo", driver.title)
        assertEquals(listOf("rego4k demo", "Policies", "Debugger", "OpenAPI", "LSP"), driver.findElements(By.cssSelector("#navigation a")).map { it.text })
        assertEquals(listOf("/openapi.json", "/debugger/openapi.json"), driver.findElements(By.cssSelector(".json a")).map { it.text })
        val operations = driver.findElements(By.cssSelector(".operations a")).map { it.text }
        assertTrue(operations.containsAll(listOf("POST /v1/data/{path}", "POST /v1/signed/data/{path}", "POST /api/format"))) { operations.toString() }
    }

    @Test
    fun `the tab LSP tells how to set up each editor, with the path of the start script`() {
        val script = Files.createTempFile("rego4k-lsp", "").toFile().apply { deleteOnExit() }
        val lsp = DatastarWebDriver(Demo(script))
        lsp.get("/")
        lsp.findElement(By.linkText("LSP")).click()
        assertEquals("Language server - rego4k demo", lsp.title)
        assertTrue(lsp.findElement(By.id("process")).text.contains("It does not connect to this demo server"))
        assertEquals("The start script on this computer is ${script.path}.", lsp.findElement(By.id("script")).text)
        assertEquals(listOf("vscode", "neovim", "intellij", "helix", "emacs"), lsp.findElements(By.cssSelector("section.editor")).map { it.getAttribute("id") })
        for (editor in listOf("vscode", "neovim", "intellij", "helix", "emacs")) {
            assertTrue(lsp.findElement(By.id(editor)).text.contains(script.path)) { editor }
        }
    }

    @Test
    fun `without the path of the start script, the tab LSP tells how to get it`() {
        driver.get("/lsp")
        assertTrue(text("script").startsWith("It prints the path of the start script.")) { text("script") }
        assertTrue(text("neovim").contains("cmd = { '/path/to/rego4k-lsp' }")) { text("neovim") }
    }

    @Test
    fun `the paths of OPA's API go to the decision server, and an unknown policy gives 404`() {
        val response = demo(Request(GET, "/v1/data/httpapi/authz/allow?input=%7B%22user%22%3A%22alice%22%2C%22method%22%3A%22GET%22%2C%22path%22%3A%22%2Freports%2Fq3%22%7D"))
        assertEquals(OK, response.status)
        assertEquals("""{"result":true}""", response.bodyString())
        assertEquals(NOT_FOUND, demo(Request(GET, "/policies/payroll")).status)
    }
}
