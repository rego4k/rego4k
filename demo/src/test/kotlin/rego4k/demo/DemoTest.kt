package rego4k.demo

import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.BAD_REQUEST
import org.http4k.core.Status.Companion.NOT_FOUND
import org.http4k.core.Status.Companion.OK
import org.http4k.core.Status.Companion.SEE_OTHER
import org.http4k.webdriver.datastar.DatastarWebDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openqa.selenium.By
import rego4k.debugger.models.Action
import rego4k.debugger.models.Field
import rego4k.demo.files.DemoFiles
import rego4k.demo.pages.DocsLinks
import rego4k.demo.pages.FONTSHARE
import rego4k.demo.pages.TOKENS_PATH
import rego4k.encodings.JsonReader
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.signing.encodings.CanonicalJson
import java.io.File
import java.util.Base64
import java.net.URI

/** The pages of the demo in the Datastar web driver: a user browses the policies, chooses examples and opens the debugger. */
class DemoTest {
    private val demo = Demo()

    private val driver: DatastarWebDriver = DatastarWebDriver({ request: Request ->
        // The driver sends a relative URL as it is, for example the actions of the debugger and of the editors. A browser
        // resolves it against the URL of the page, as this does.
        demo(if (request.uri.path.startsWith("/")) request else request.uri(request.uri.path(URI(driver.currentUrl).resolve(request.uri.path).path)))
    })

    private fun text(id: String) = driver.findElement(By.id(id)).text

    private fun example(bundle: String, name: String) = DemoFiles.file("bundles/$bundle/examples/$name.json").readText().trim()

    @Test
    fun `the list shows each policy, and a click opens the page of the policy`() {
        driver.get("/")
        assertEquals("Policies - rego4k demo", driver.title)
        val titles = listOf("RBAC for an HTTP API", "Change windows", "Data filtering", "Expense approval with http.send", "Kubernetes admission", "Order approval with a shared library", "The policies of a company platform")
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
        assertEquals(listOf("rego4k demo", "Policies", "Decisions", "Debugger", "Tree shaking", "OpenAPI", "rego4k.dev", "GitHub"), driver.findElements(By.cssSelector("#navigation a")).map { it.text })
        assertEquals("/design-system/assets/favicon.svg", driver.findElement(By.cssSelector("link[rel=icon]")).getAttribute("href"))
        assertEquals(1, driver.findElements(By.cssSelector("#navigation .home svg")).size)
        val files = driver.findElements(By.cssSelector("#explorer li.file")).map { it.text }
        assertTrue(files.containsAll(listOf("filter.rego", "data.json", "auditor.input.json"))) { files.toString() }
        assertEquals("decision := data.documents.filter.visible", text("query"))
        assertEquals(example("documents", "auditor"), text("input").trim())
        driver.findElement(By.id("start")).click()
        driver.findElement(By.id("continue")).click()
        assertTrue(text("result").contains("Architecture overview") && !text("result").contains("Salaries")) { text("result") }
    }

    @Test
    fun `the debugger shows the description of the example of the input`() {
        driver.get("/policies/default")
        driver.findElement(By.id("example-carol-deletes-a-user")).click()
        driver.findElement(By.id("open-debugger")).click()
        assertEquals(listOf("carol-deletes-a-user"), driver.findElements(By.cssSelector("#examples .selected")).map { it.text })
        assertTrue(text("example-description").startsWith("Carol has the roles viewer and admin.")) { text("example-description") }
        driver.findElements(By.cssSelector("#examples li")).single { it.text == "unknown-user" }.click()
        assertTrue(text("example-description").startsWith("Mallory is not in data.httpapi.users")) { text("example-description") }
        // The files have no row for a description: it shows above the editor of its example input.
        val files = driver.findElements(By.cssSelector("#explorer li.file")).map { it.text }
        assertTrue(files.contains("carol-deletes-a-user.input.json") && files.none { it.endsWith(".md") }) { files.toString() }
        driver.findElements(By.cssSelector("#explorer li.file")).single { it.text == "carol-deletes-a-user.input.json" }.click()
        val description = driver.findElement(By.cssSelector("#file-description .example-description")).text
        assertTrue(description.startsWith("Carol has the roles viewer and admin.")) { description }
        driver.findElement(By.id("edit-description")).click()
        assertTrue(text("editor").startsWith("Carol has the roles `viewer` and `admin`.")) { text("editor") }
        driver.findElement(By.id("show-example")).click()
        assertEquals("carol-deletes-a-user.input.json", driver.findElement(By.cssSelector("#explorer li.focused")).text)
    }

    @Test
    fun `Test in the debugger runs the tests of the bundle, and shows each test with its outcome`() {
        driver.get("/policies/default")
        driver.findElement(By.id("open-debugger")).click()
        assertTrue(driver.findElements(By.id("tool-output")).isEmpty())
        driver.findElement(By.id("tool-test")).click()
        assertTrue(text("tool-summary").startsWith("Test PASS: ")) { text("tool-summary") }
        val names = driver.findElements(By.cssSelector("#tests .name")).map { it.text }
        assertTrue("data.httpapi.authz_test.test_viewer_reads_a_report" in names) { names.toString() }
        assertEquals(setOf("PASS"), driver.findElements(By.cssSelector("#tests .outcome")).map { it.text }.toSet())
    }

    @Test
    fun `Parse in the debugger shows the AST of the module in the editor`() {
        driver.get("/policies/kubernetes")
        driver.findElement(By.id("open-debugger")).click()
        driver.findElement(By.id("tool-parse")).click()
        assertEquals("Parse The AST of admission.rego, as opa parse --format json writes it.", text("tool-summary"))
        assertTrue(text("tool-text").contains("\"package\": {")) { text("tool-text") }
    }

    @Test
    fun `Format in the debugger formats the module in the editor as opa fmt does`() {
        driver.get("/policies/kubernetes")
        driver.findElement(By.id("open-debugger")).click()
        driver.findElement(By.id("tool-format")).click()
        assertEquals("Format admission.rego is formatted already.", text("tool-summary"))
    }

    @Test
    fun `Explain and Partial in the debugger explain the decision, and evaluate it with the input unknown`() {
        driver.get("/policies/default")
        driver.findElement(By.id("open-debugger")).click()
        driver.findElement(By.id("tool-explain")).click()
        assertTrue(text("tool-summary").startsWith("Explain 1 solution, ")) { text("tool-summary") }
        assertTrue(text("tool-text").lines().first().startsWith("query:1")) { text("tool-text") }
        driver.findElement(By.id("tool-partial")).click()
        assertTrue(text("tool-summary").startsWith("Partial ")) { text("tool-summary") }
        assertTrue(text("tool-text").contains("\"partial\"")) { text("tool-text") }
    }

    @Test
    fun `each page has a footer with a chip for each module of the demo, which links to its section of the docs`() {
        val chips = DocsLinks.MODULES.map { it.label }
        driver.get("/")
        assertEquals(chips, driver.findElements(By.cssSelector("#modules .chip")).map { it.text })
        assertEquals("https://rego4k.dev/docs/modules/#rego4k-server-debugger", driver.findElement(By.id("module-rego4k-server-debugger")).getAttribute("href"))
        driver.findElement(By.linkText("Debugger")).click()
        assertEquals(chips, driver.findElements(By.cssSelector("#modules .chip")).map { it.text })
        driver.findElement(By.linkText("OpenAPI")).click()
        assertEquals(chips, driver.findElements(By.cssSelector("#modules .chip")).map { it.text })
    }

    /** The texts of the elements that match the CSS [selector] and that show. */
    private fun shown(selector: String) = driver.findElements(By.cssSelector(selector)).filter { it.isDisplayed }.map { it.text }

    @Test
    fun `the debugger adds, renames and deletes the files of a built-in bundle on the page, with no Save and no note`() {
        driver.get("/debugger/")
        driver.findElements(By.cssSelector("#catalog li")).single { it.text.startsWith("orders") }.click()
        assertEquals(emptyList<String>(), driver.findElements(By.cssSelector("#read-only, #save")).map { it.text })
        driver.findElement(By.id("path")).run { clear(); sendKeys("lib/strings/new.rego") }
        driver.findElement(By.id("add-file")).click()
        assertEquals("Added lib/strings/new.rego.", text("status"))
        assertEquals("lib/strings/new.rego", text("file-name"))
        driver.findElement(By.id("path")).run { clear(); sendKeys("lib/new.rego") }
        driver.findElement(By.id("rename-file")).click()
        assertEquals("Renamed lib/strings/new.rego to lib/new.rego.", text("status"))
        driver.findElement(By.id("delete-file")).click()
        assertEquals("Deleted lib/new.rego.", text("status"))
        assertTrue(files().none { it.text == "new.rego" }) { files().map { it.text }.toString() }
    }

    @Test
    fun `the panel of the debugger has a tab that loads a bundle and a tab that chooses a file, and it closes`() {
        driver.get("/debugger/")
        // No bundle is open, so the first view shows the tab of the bundles.
        assertEquals(listOf("Bundles"), shown(".panel-bar .tab.chosen"))
        assertEquals(listOf("default", "change-windows", "documents", "expenses", "kubernetes", "orders", "platform"), shown("#catalog .name"))
        assertEquals(emptyList<String>(), shown("#explorer li"))

        driver.findElements(By.cssSelector("#catalog li")).single { it.text.startsWith("orders") }.click()
        assertEquals(listOf("Files"), shown(".panel-bar .tab.chosen"))
        assertEquals(emptyList<String>(), shown("#catalog .name"))
        assertTrue(shown("#explorer li").containsAll(listOf("lib", "money.rego", "orders", "approval.rego"))) { shown("#explorer li").toString() }
        driver.findElements(By.cssSelector("#explorer li.file")).single { it.text == "money.rego" }.click()
        assertEquals("lib/money.rego", driver.findElement(By.id("file-name")).text)

        driver.findElement(By.id("tab-bundles")).click()
        assertEquals(listOf("orders"), shown("#catalog .opened .name"))
        driver.findElement(By.id("tab-files")).click()
        assertEquals("money.rego", shown("#explorer .focused").single())

        driver.findElement(By.id("toggle-explorer")).click()
        assertEquals(emptyList<String>(), shown("#explorer li") + shown(".panel-bar .tab"))
        assertTrue("explorer-closed" in driver.findElement(By.cssSelector("main.ide")).getAttribute("class").orEmpty())
        driver.findElement(By.id("start")).click()
        assertEquals(emptyList<String>(), shown("#explorer li"))
        driver.findElement(By.id("toggle-explorer")).click()
        assertTrue(shown("#explorer li").contains("money.rego")) { shown("#explorer li").toString() }
    }

    @Test
    fun `the link from the page of a policy opens the page of the decisions with the chosen example`() {
        driver.get("/policies/default")
        driver.findElement(By.id("example-carol-deletes-a-user")).click()
        driver.findElement(By.id("decide")).click()
        assertEquals("/policies/default/decisions?example=carol-deletes-a-user", driver.currentUrl)
        assertEquals("Decisions: RBAC for an HTTP API - rego4k demo", driver.title)
        assertEquals(example("default", "carol-deletes-a-user"), input())
        assertTrue(driver.findElements(By.cssSelector("#colours-input .tok-string")).isNotEmpty())
    }

    @Test
    fun `the page of the decisions shows the description of the chosen example above the input, and of each example that the user chooses`() {
        driver.get("/policies/default")
        driver.findElement(By.id("example-carol-deletes-a-user")).click()
        driver.findElement(By.id("decide")).click()
        assertEquals("Example: carol-deletes-a-user", driver.findElement(By.cssSelector("#example-description h2")).text)
        assertEquals("Carol has the roles viewer and admin. An admin can delete a user, so the policy allows the DELETE.", description())
        assertEquals(listOf("allows"), driver.findElements(By.cssSelector("#example-description strong")).map { it.text })
        assertEquals(listOf("viewer", "admin", "DELETE"), driver.findElements(By.cssSelector("#example-description code")).map { it.text })
        assertEquals("carol-deletes-a-user.input.json", driver.findElement(By.cssSelector("#explorer li.focused")).text)
        examples().first { it.text == "unknown-user.input.json" }.click()
        assertTrue(description().startsWith("Mallory is not in data.httpapi.users")) { description() }
        assertEquals("unknown-user.input.json", driver.findElement(By.cssSelector("#explorer li.focused")).text)
        // The description stays while the user asks for a decision.
        driver.findElement(By.id("decide")).click()
        assertTrue(description().startsWith("Mallory is not in data.httpapi.users")) { description() }
    }

    @Test
    fun `an example with no description shows only its name above the input`() {
        driver.get("/policies/kubernetes")
        driver.findElement(By.id("decide")).click()
        assertEquals("Example: compliant-pod", text("example-description"))
        assertEquals(emptyList<String>(), driver.findElements(By.cssSelector("#example-description .markdown")).map { it.text })
    }

    private fun description() = driver.findElement(By.cssSelector("#example-description .markdown")).text

    @Test
    fun `the choice of a bundle on the page of the decisions opens the bundle with its first example and its decision`() {
        driver.get("/policies/default")
        driver.findElement(By.id("decide")).click()
        assertEquals(listOf("default"), chosenBundle())
        driver.findElement(By.cssSelector("#bundle-choice summary")).click()
        driver.findElement(By.id("bundle-kubernetes")).click()
        assertEquals("/policies/kubernetes/decisions", driver.currentUrl)
        assertEquals("Decisions: Kubernetes admission - rego4k demo", driver.title)
        assertEquals(listOf("kubernetes"), chosenBundle())
        assertEquals(example("kubernetes", "compliant-pod"), input())
        assertEquals("Example: compliant-pod", text("example-description"))
        assertTrue(text("decisions").contains("/bundles/kubernetes/v1/data/kubernetes/admission/review")) { text("decisions") }
        driver.findElement(By.id("decide")).click()
        assertEquals(listOf("200 OK", "200 OK"), driver.findElements(By.cssSelector("#decision .status")).map { it.text })
        // The link of the chosen bundle opens it again, with its first example.
        type("{}")
        driver.findElement(By.id("bundle-kubernetes")).click()
        assertEquals(example("kubernetes", "compliant-pod"), input())
    }

    @Test
    fun `the path of the choice of a bundle names the bundle and the example, and an unknown bundle gives 404`() {
        val response = demo(Request(GET, "/decisions?bundle=default&example=unknown-user"))
        assertEquals(SEE_OTHER, response.status)
        assertEquals("/policies/default/decisions?example=unknown-user", response.header("Location"))
        assertEquals("/policies/kubernetes/decisions", demo(Request(GET, "/decisions?bundle=kubernetes&example=nothing")).header("Location"))
        assertEquals(NOT_FOUND, demo(Request(GET, "/decisions?bundle=payroll")).status)
    }

    private fun chosenBundle() = driver.findElements(By.cssSelector("#bundle-choice a.chosen")).map { it.text }

    @Test
    fun `Debugger in the navigation opens the decision of the first bundle with its first example, ready to debug`() {
        driver.get("/")
        driver.findElements(By.cssSelector("#navigation a")).single { it.text == "Debugger" }.click()
        assertEquals("default", text("bundle-name"))
        assertEquals("decision := data.httpapi.authz.decision", text("query"))
        assertTrue("alice-edits-a-report" in shown("#examples .selected"))
        driver.findElement(By.id("start")).click()
        assertEquals("Paused at step 5: Enter data.httpapi.authz.decision", text("status"))
    }

    @Test
    fun `Decisions in the navigation of each page opens the decisions of the first bundle with its first example`() {
        for (page in listOf("/", "/debugger/")) {
            driver.get(page)
            driver.findElements(By.cssSelector("#navigation a")).single { it.text == "Decisions" }.click()
            assertEquals("/policies/default/decisions", driver.currentUrl) { page }
            assertEquals("Decisions: RBAC for an HTTP API - rego4k demo", driver.title)
            assertEquals(listOf("default"), chosenBundle())
            assertEquals(example("default", "alice-edits-a-report"), input())
            assertEquals("Example: alice-edits-a-report", driver.findElement(By.cssSelector("#example-description h2")).text)
            assertEquals("docs-decisions", driver.findElement(By.cssSelector(".docs-link")).getDomAttribute("id"))
        }
        driver.findElement(By.id("decide")).click()
        assertTrue(text("signed").contains("\"entrypoint\": \"httpapi/authz/decision\"")) { text("signed") }
    }

    @Test
    fun `a click on an example copies it into the input`() {
        driver.get("/policies/kubernetes/decisions")
        assertEquals(example("kubernetes", "compliant-pod"), input())
        examples().first { it.text == "privileged-pod-from-docker-hub.input.json" }.click()
        assertEquals(example("kubernetes", "privileged-pod-from-docker-hub"), input())
    }

    @Test
    fun `Decide shows the decision and the signed decision`() {
        driver.get("/policies/default/decisions?example=carol-deletes-a-user")
        driver.findElement(By.id("decide")).click()
        assertTrue(text("result").contains("\"allow\": true")) { text("result") }
        assertTrue(driver.findElements(By.cssSelector("#result .tok-string")).map { it.text }.contains("\"allow\""))
        assertEquals(listOf("200 OK", "200 OK"), driver.findElements(By.cssSelector("#decision .status")).map { it.text })
        assertTrue(driver.findElements(By.cssSelector("#decision .time")).all { it.text.endsWith(" ms") })
        assertTrue(text("signed").contains("\"entrypoint\": \"httpapi/authz/decision\"")) { text("signed") }
        assertTrue(text("signed").contains("\"subject\": \"visitor\"")) { text("signed") }
    }

    @Test
    fun `before Decide, the page has no Verify button, and Verify after Decide shows a valid decision with its digests`() {
        driver.get("/policies/default")
        driver.findElement(By.id("example-carol-deletes-a-user")).click()
        driver.findElement(By.id("decide")).click()
        assertTrue(driver.findElements(By.id("verify")).isEmpty())
        driver.findElement(By.id("decide")).click()
        assertTrue(text("verification").contains("Verify the envelope")) { text("verification") }
        driver.findElement(By.id("verify")).click()
        assertTrue(text("verification-result").startsWith("Valid:")) { text("verification-result") }
        val facts = text("verification-facts")
        assertTrue(facts.contains("rego4k-demo") && facts.contains("CN=leaf") && facts.contains("visitor (issuer rego4k-demo)")) { facts }
        assertEquals(listOf("match", "match", "match"), driver.findElements(By.cssSelector("#digests li")).map { it.getAttribute("class") })
    }

    @Test
    fun `Verify gives the files and the cosign command, and the input file is the canonical input that the subject digests`() {
        driver.get("/policies/default/decisions?example=carol-deletes-a-user")
        driver.findElement(By.id("decide")).click()
        driver.findElement(By.id("verify")).click()
        assertEquals(COSIGN, text("cosign-command"))
        val envelope = download("download-decision-json")
        assertTrue(envelope.contains("\"payloadType\":\"application/vnd.in-toto+json\"")) { envelope }
        val input = download("download-input-json")
        assertEquals(JsonReader.parse(example("default", "carol-deletes-a-user")), JsonReader.parse(input))
        assertEquals(CanonicalJson.write(JsonReader.parse(input)), input)
        assertTrue(download("download-demo-pub").startsWith("-----BEGIN PUBLIC KEY-----"))
    }

    @Test
    fun `after a change of the input, Verify tells that the input digest is not the digest of the input on the page`() {
        driver.get("/policies/default/decisions?example=carol-deletes-a-user")
        driver.findElement(By.id("decide")).click()
        type("""{"user": "bob", "method": "DELETE", "path": "/users/dave"}""")
        driver.findElement(By.id("verify")).click()
        assertTrue(text("verification-result").startsWith("Valid:"))
        assertEquals(listOf("mismatch", "match", "match"), driver.findElements(By.cssSelector("#digests li")).map { it.getAttribute("class") })
        type("")
        driver.findElement(By.id("verify")).click()
        assertEquals("The input on this page is not JSON, so the page cannot compare its digest.", text("verification-result"))
    }

    @Test
    fun `an envelope that is not valid gives the reason`() {
        val response = demo(Request(POST, "/policies/default/decisions/verify").header("Content-Type", "application/json").body("""{"input": "{}", "envelope": "{}"}"""))
        assertTrue(response.bodyString().contains("Not valid: the envelope has no array signatures")) { response.bodyString() }
    }

    /** The text of the `data:` URL of the link with the [id]. */
    private fun download(id: String) =
        String(Base64.getDecoder().decode(driver.findElement(By.id(id)).getAttribute("href")!!.substringAfter(";base64,")))

    @Test
    fun `an edited input gives another decision`() {
        driver.get("/policies/default/decisions?example=carol-deletes-a-user")
        type("""{"user": "bob", "method": "DELETE", "path": "/users/dave"}""")
        driver.findElement(By.id("decide")).click()
        assertTrue(text("result").contains("\"allow\": false")) { text("result") }
    }

    @Test
    fun `an input that is not JSON shows the error, and the page does not call the server`() {
        driver.get("/policies/default/decisions")
        type("""{"user": """)
        driver.findElement(By.id("decide")).click()
        assertTrue(text("decision").startsWith("the input is not JSON")) { text("decision") }
        assertTrue(driver.findElements(By.cssSelector("#decision .status")).isEmpty())
    }

    @Test
    fun `after a change of the input, the editor gets its errors from a path relative to the page of the decisions`() {
        // The driver does not send the action of an input event with a delay, so the test sends it.
        val response = demo(Request(POST, URI("/policies/default/decisions").resolve(Action.text(Field.INPUT).path).path).header("Content-Type", "application/json").body("""{"input": "{\"user\": "}"""))
        assertEquals(OK, response.status)
        assertTrue(response.bodyString().contains("""id="errors-input"""")) { response.bodyString() }
        assertTrue(response.bodyString().contains("the input is not JSON")) { response.bodyString() }
        assertEquals(BAD_REQUEST, demo(Request(POST, "/policies/default/decisions").header("Content-Type", "application/json").body("{}")).status)
    }

    @Test
    fun `a policy that calls http send asks the staff directory, and the server refuses to sign its decision`() {
        driver.get("/policies/expenses/decisions?example=self-approval")
        driver.findElement(By.id("decide")).click()
        assertTrue(text("result").contains("only erin, the manager of carol, can approve")) { text("result") }
        assertEquals(listOf("200 OK", "500 Internal Server Error"), driver.findElements(By.cssSelector("#decision .status")).map { it.text })
        assertTrue(text("signed").contains("the query called an impure builtin")) { text("signed") }
    }

    @Test
    fun `the switch Only pure builtins is off at first, and on it shows that the pure engine does not compile a policy that calls http send`() {
        driver.get("/policies/expenses")
        driver.findElement(By.id("example-self-approval")).click()
        driver.findElement(By.id("decide")).click()
        assertEquals(null, driver.findElement(By.id("pure")).getAttribute("checked"))
        driver.findElement(By.id("decide")).click()
        assertTrue(driver.findElements(By.id("pure-error")).isEmpty())
        driver.findElement(By.id("pure")).click()
        driver.findElement(By.id("decide")).click()
        assertTrue(text("result").contains("only erin, the manager of carol, can approve")) { text("result") }
        assertTrue(text("pure-error").contains("rego_type_error")) { text("pure-error") }
    }

    @Test
    fun `with the switch on, a policy with only pure and provided builtins gives the same decision`() {
        driver.get("/policies/default/decisions?example=carol-deletes-a-user")
        driver.findElement(By.id("pure")).click()
        driver.findElement(By.id("decide")).click()
        assertEquals(JsonReader.parse(text("result")), JsonReader.parse(text("pure-result")))
        type("")
        driver.findElement(By.id("decide")).click()
        assertTrue(text("pure-result").isNotEmpty())
    }

    @Test
    fun `the link to the debugger carries the edited input`() {
        val edited = """{"user": "bob", "method": "GET", "path": "/users/bob"}"""
        driver.get("/policies/default/decisions")
        type(edited)
        driver.findElement(By.id("open-debugger")).click()
        assertEquals("Debugger - rego4k demo", driver.title)
        assertEquals("decision := data.httpapi.authz.decision", text("query"))
        assertEquals(JsonReader.parse(edited), JsonReader.parse(text("input")))
    }

    private fun input() = text("input")

    private fun examples() = driver.findElements(By.cssSelector("#explorer li.file"))

    /** Replaces the text of the editor of the input with the [text], as a user types it. */
    private fun type(text: String) {
        val editor = driver.findElement(By.id("input"))
        editor.clear()
        editor.sendKeys(text)
    }

    @Test
    fun `each screen links to its docs on rego4k_dev`() {
        fun links() = driver.findElements(By.cssSelector(".docs-link")).map { it.getDomAttribute("id") + " " + it.getDomAttribute("href") }
        driver.get("/")
        assertEquals(listOf("docs-policies https://rego4k.dev/docs/server/"), links())
        driver.findElement(By.linkText("RBAC for an HTTP API")).click()
        assertEquals(listOf("docs-policy https://rego4k.dev/docs/bundles/"), links())
        driver.findElement(By.id("example-carol-deletes-a-user")).click()
        driver.findElement(By.id("decide")).click()
        assertEquals(listOf("docs-decisions https://rego4k.dev/docs/server/#the-hosted-bundles"), links())
        driver.findElement(By.id("decide")).click()
        assertEquals(
            listOf("docs-decisions https://rego4k.dev/docs/server/#the-hosted-bundles", "docs-signed-decision https://rego4k.dev/decision/v2/"),
            links(),
        )
        driver.findElement(By.id("open-debugger")).click()
        val debugger = listOf("docs-debugger https://rego4k.dev/docs/debugger/", "docs-editor https://rego4k.dev/guides/debugger/#step-through-a-policy")
        assertEquals(debugger, links())
        driver.findElement(By.id("start")).click()
        assertEquals(debugger, links())
        driver.findElements(By.cssSelector("#navigation a")).single { it.text == "Tree shaking" }.click()
        assertEquals(listOf("docs-shaking https://rego4k.dev/docs/bundles/#tree-shaking"), links())
        driver.findElement(By.linkText("OpenAPI")).click()
        assertEquals(listOf("docs-openapi https://rego4k.dev/docs/server/#the-modules"), links())
    }

    @Test
    fun `the navigation opens the OpenAPI descriptions of the server and of the debugger`() {
        driver.get("/")
        driver.findElement(By.linkText("OpenAPI")).click()
        assertEquals("OpenAPI - rego4k demo", driver.title)
        assertEquals(listOf("rego4k demo", "Policies", "Decisions", "Debugger", "Tree shaking", "OpenAPI", "rego4k.dev", "GitHub"), driver.findElements(By.cssSelector("#navigation a")).map { it.text })
        assertEquals(listOf("/openapi.json", "/debugger/openapi.json"), driver.findElements(By.cssSelector(".json a")).map { it.text })
        val operations = driver.findElements(By.cssSelector(".operations a")).map { it.text }
        assertTrue(operations.containsAll(listOf("POST /v1/data/{path}", "POST /v1/signed/data/{path}", "POST /api/format"))) { operations.toString() }
    }

    @Test
    fun `tree shaking from the navigation shakes the bundle platform for two decisions, and shows the decision that keeps each rule`() {
        driver.get("/")
        driver.findElements(By.cssSelector("#navigation a")).single { it.text == "Tree shaking" }.click()
        assertEquals("platform", driver.findElement(By.cssSelector("#bundle option[selected]")).text)
        assertEquals(listOf("api/authz/decision", "deployments/approval/decision"), chips())
        assertEquals("", driver.findElement(By.id("entrypoint")).getAttribute("value"))
        assertEquals(
            listOf("api/authz/decision", "documents/access/decision", "deployments/approval/decision", "billing/refunds/decision", "api/authz/rate_limit"),
            driver.findElements(By.cssSelector("#entrypoint-list option")).take(5).map { it.getAttribute("value") },
        )
        assertTrue(text("status").startsWith("Tree shaking for api/authz/decision, deployments/approval/decision keeps 156 lines, deletes 252")) { text("status") }
        assertEquals(listOf("data.json", "policy.rego", "data.json", "policy.rego", "audit.rego", "calendar.rego", "roles.rego", "text.rego"), keptFiles())
        driver.findElements(By.cssSelector("#explorer li.file")).single { it.text == "roles.rego" }.click()
        assertEquals(
            listOf(
                "has_role api/authz/decision deployments/approval/decision",
                "is_admin api/authz/decision",
                "member_of deployments/approval/decision",
            ),
            keptRules(),
        )
        assertTrue(lines("deleted").contains("is_contractor(user) if has_role(user, \"contractor\")")) { lines("deleted").toString() }

        driver.findElement(By.id("remove-1")).click()
        assertEquals(listOf("api/authz/decision"), chips())
        driver.findElement(By.id("shake")).click()
        assertTrue(text("status").startsWith("Tree shaking for api/authz/decision keeps 82 lines, deletes 326")) { text("status") }
        assertEquals(listOf("5", "13"), listOf("kept-files", "removed-files").map(::text))
        assertEquals(listOf("data.json", "policy.rego", "audit.rego", "roles.rego", "text.rego"), keptFiles())
        assertEquals("api/authz/policy.rego: 32 lines kept, 6 deleted, 0 added", text("file-title"))
        assertTrue(lines("deleted").contains("rate_limit := 600 if roles.has_role(input.user, \"service\")")) { lines("deleted").toString() }
    }

    @Test
    fun `tree shaking of the bundle platform for other decisions keeps other files`() {
        driver.get("/")
        driver.findElements(By.cssSelector("#navigation a")).single { it.text == "Tree shaking" }.click()
        driver.findElement(By.id("remove-1")).click()
        driver.findElement(By.id("remove-0")).click()
        assertEquals(emptyList<String>(), chips())
        assertFalse(driver.findElement(By.id("shake")).isEnabled)
        val field = driver.findElement(By.id("entrypoint"))
        field.sendKeys("billing/refunds/decision")
        driver.findElement(By.id("add")).click()
        driver.findElement(By.id("shake")).click()
        assertTrue(text("status").startsWith("Tree shaking for billing/refunds/decision keeps 104 lines, deletes 304")) { text("status") }
        assertEquals(listOf("data.json", "policy.rego", "audit.rego", "calendar.rego", "money.rego", "roles.rego", "text.rego"), keptFiles())

        driver.findElement(By.id("entrypoint")).sendKeys("documents/access/decision")
        driver.findElement(By.id("shake")).click()
        assertEquals(listOf("billing/refunds/decision", "documents/access/decision"), chips())
        assertTrue(text("status").startsWith("Tree shaking for billing/refunds/decision, documents/access/decision keeps")) { text("status") }
    }

    /** The entrypoints of the chips of the tree shaking page. */
    private fun chips() = driver.findElements(By.cssSelector("#entrypoints .chip .name")).map { it.text }

    /** The rules of the panel of the kept rules, as the name of each rule and the entrypoints that reach it. */
    private fun keptRules() = driver.findElements(By.cssSelector("#kept-rules li")).map { rule ->
        (listOf(rule.findElement(By.cssSelector(".head")).text.substringBefore('(')) + rule.findElements(By.cssSelector(".reached-by .chip")).map { it.text }).joinToString(" ")
    }

    /** The text of each line of the code view with the [change], for example `deleted`. */
    private fun lines(change: String) = driver.findElements(By.cssSelector("#code .line.$change .text")).map { it.text.trim() }

    /** The names of the files of the explorer of the tree shaking page that the shaken bundle keeps. */
    private fun keptFiles() = driver.findElements(By.cssSelector("#explorer li.file:not(.removed)")).map { it.text }

    @Test
    fun `the link from the page of a policy opens tree shaking for its decision, in the navigation of the demo`() {
        driver.get("/policies/orders")
        driver.findElement(By.id("open-shaking")).click()
        assertEquals("/shaking/?bundle=orders&entrypoint=orders%2Fapproval%2Fdecision", driver.currentUrl)
        assertEquals("Tree shaking - rego4k demo", driver.title)
        assertEquals("Tree shaking", driver.findElements(By.cssSelector("#navigation a"))[4].text)
        assertEquals(listOf("orders/approval/decision"), chips())
        assertEquals(listOf("strings.rego", "approval_test.rego"), driver.findElements(By.cssSelector("#explorer li.removed")).map { it.text })
        driver.findElements(By.cssSelector("#explorer li.file")).single { it.text == "approval.rego" }.click()
        val deleted = driver.findElements(By.cssSelector("#code .line.deleted .text")).map { it.text.trim() }
        assertTrue(deleted.contains("can_read if roles.is_admin(input.user)")) { deleted.toString() }
        driver.findElements(By.cssSelector("#explorer li.file")).single { it.text == "roles.rego" }.click()
        val kept = driver.findElements(By.cssSelector("#code .line:not(.deleted):not(.added) .text")).map { it.text.trim() }
        assertTrue(kept.contains("is_buyer(user) if \"buyer\" in user.roles") && !kept.contains("is_auditor(user) if \"auditor\" in user.roles")) { kept.toString() }
    }

    @Test
    fun `tree shaking for the decision of each policy keeps the files that the decision needs`() {
        for (name in listOf("default", "kubernetes", "documents", "change-windows", "expenses", "orders", "platform")) {
            driver.get("/policies/$name")
            driver.findElement(By.id("open-shaking")).click()
            assertTrue(text("status").startsWith("Tree shaking for ")) { "$name: ${text("status")}" }
            assertTrue(driver.findElements(By.cssSelector("#explorer li.file:not(.removed)")).isNotEmpty()) { name }
        }
        val dryRun = JsonReader.parse(demo(Request(GET, "/bundles/orders/v1/shaking?entrypoint=orders/approval/decision")).bodyString()) as Obj
        assertEquals(listOf("orders/approval_test.rego", "lib/strings.rego"), (dryRun["removedFiles"] as Arr).map { (it as Str).value }.sortedDescending())
    }

    @Test
    fun `each page loads the fonts and the tokens of the design system, then the tokens of the modules, and nothing from another host except Fontshare`() {
        val pages = listOf("/", "/policies/kubernetes", "/policies/default/decisions", "/debugger/", "/shaking/", "/openapi")
        for (page in pages) {
            driver.get(page)
            val stylesheets = driver.findElements(By.cssSelector("link[rel=stylesheet]")).map { it.getAttribute("href") }
            assertEquals(listOf(FONTSHARE, "/design-system/fonts/fonts.css", "/design-system/tokens.css", TOKENS_PATH), stylesheets) { page }
            val loads: List<String> = driver.findElements(By.cssSelector("link[href], script[src], img[src], iframe[src]")).map { it.getAttribute("href") ?: it.getAttribute("src")!! }
            val hosts = loads.mapNotNull { Regex("^(?:https?:)?//([^/]+)").find(it)?.groupValues?.get(1) }.toSet()
            assertEquals(setOf("api.fontshare.com", "cdn.fontshare.com"), hosts) { page }
        }
    }

    @Test
    fun `the demo serves the tokens of the modules, which take the tokens of the site`() {
        val response = demo(Request(GET, TOKENS_PATH))
        assertEquals(OK, response.status)
        assertTrue(response.header("content-type")!!.startsWith("text/css"))
        assertTrue(response.bodyString().contains("--panel: var(--color-surface);")) { response.bodyString() }
    }

    @Test
    fun `the demo serves the tokens, the fonts and the assets of the design system of the site`() {
        val files = mapOf(
            "tokens.css" to "text/css",
            "fonts/fonts.css" to "text/css",
            "fonts/jetbrains-mono-latin.woff2" to "application/x-font-woff2",
            "fonts/jetbrains-mono-OFL.txt" to "text/plain",
            "assets/favicon.svg" to "image/svg+xml",
        )
        for ((path, type) in files) {
            val response = demo(Request(GET, "/design-system/$path"))
            assertEquals(OK, response.status) { path }
            assertTrue(response.header("content-type")!!.startsWith(type)) { "$path: ${response.header("content-type")}" }
            assertTrue(response.body.payload.array().contentEquals(File("../site/content/design-system/$path").readBytes())) { path }
        }
    }

    @Test
    fun `the paths of OPA's API go to the decision server, and an unknown policy gives 404`() {
        val response = demo(Request(GET, "/v1/data/httpapi/authz/allow?input=%7B%22user%22%3A%22alice%22%2C%22method%22%3A%22GET%22%2C%22path%22%3A%22%2Freports%2Fq3%22%7D"))
        assertEquals(OK, response.status)
        assertEquals("""{"result":true}""", response.bodyString())
        assertEquals(NOT_FOUND, demo(Request(GET, "/policies/payroll")).status)
    }

    private companion object {
        /** The command of cosign v2, with the flags of `doc/cosign_verify-blob-attestation.md` of cosign v2.5.3. */
        val COSIGN = "cosign verify-blob-attestation --key demo.pub --signature decision.json \\\n  --type https://rego4k.dev/decision/v2 --insecure-ignore-tlog=true input.json"
    }
}
