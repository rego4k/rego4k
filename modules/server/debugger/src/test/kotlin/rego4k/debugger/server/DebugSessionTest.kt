package rego4k.debugger.server

import org.http4k.webdriver.datastar.DatastarWebDriver
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.openqa.selenium.By
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.ast.sources.Location
import rego4k.builtins.Builtins
import rego4k.caches.RegoCache
import rego4k.debugger.browser.Browser
import rego4k.debugger.signals.SourceFile
import rego4k.errors.RegoException
import rego4k.re2.Re2Engine
import rego4k.stdlib.stdlib
import rego4k.testing.Outcome
import rego4k.testing.TestCase
import rego4k.testing.TestResult
import rego4k.testing.TestRunner
import java.io.File
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds

/**
 * Tests the multi-failure [DebugSession] UI as a user interacts with it: via `DatastarWebDriver` (clicking tests,
 * Previous/Next, Step 1 / Failure step, filtering, Edit + Test tool, Run rest of suite, Continue) and via a real
 * headless browser with zero console errors.
 */
class DebugSessionTest {
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine), cache = RegoCache())
    private val files = listOf(
        SourceFile(
            "authz_test.rego",
            """
            package authz_test

            test_pass if {
                "admin" in data.roles
            }

            test_denied if {
                print("checking root")
                "root" in data.roles
            }

            todo_test_later if {
                false
            }
            """.trimIndent(),
        ),
        SourceFile(
            "billing_test.rego",
            """
            package billing_test

            test_limit if {
                100 < 50
            }
            """.trimIndent(),
        ),
        SourceFile(SourceFile.DATA_FILE, """{"roles": ["admin"]}"""),
    )

    private fun runSuite(): Pair<List<FailedTest>, SuiteSummary> {
        val modules = files.filter { it.isModule }.associate { RegoFileName(it.name) to RegoFile(it.text) }
        val results = TestRunner(rego, traced = true).run(modules, rego4k.values.Obj.of("roles" to rego4k.values.Arr(rego4k.values.Str("admin"))))
        val failures = results.filter { it.outcome == Outcome.FAIL || it.outcome == Outcome.ERROR }.map(FailedTest::from)
        val summary = SuiteSummary(
            failed = failures.size,
            passed = results.count { it.outcome == Outcome.PASS },
            skipped = results.count { it.outcome == Outcome.SKIPPED },
        )
        return failures to summary
    }

    @Test
    fun `user can navigate failed rules, filter them, switch between failure and step 1, and run the Test tool`() {
        val (failures, summary) = runSuite()
        assertEquals(2, failures.size)
        assertEquals(4, summary.total)

        DebugSession.startSuite(rego, files, failures, summary).use { session ->
            val driver = DatastarWebDriver(session.handler)
            driver.get("/")

            // Suite summary bar and package-grouped failed rules list show on first load.
            val summaryText = driver.findElement(By.id("suite-summary")).text
            assertTrue("2 failed" in summaryText && "1 passed" in summaryText && "1 skipped" in summaryText) { summaryText }
            assertEquals("1 / 2", driver.findElement(By.id("failure-counter")).text)
            val panelText = driver.findElement(By.id("failed-tests-panel")).text
            assertTrue("data.authz_test" in panelText && "test_denied" in panelText) { panelText }
            assertTrue("data.billing_test" in panelText && "test_limit" in panelText) { panelText }
            assertTrue("print: checking root" in panelText) { panelText }

            // Starts paused at the failing step with Step Back enabled.
            assertTrue(driver.findElement(By.id("status")).text.contains("Fail")) { driver.findElement(By.id("status")).text }
            assertTrue(driver.findElement(By.id("step_back")).isEnabled)

            // Switching to Step 1 starts at the entry of the test rule.
            driver.findElement(By.id("jump-start")).click()
            assertTrue(driver.findElement(By.id("status")).text.contains("Enter")) { driver.findElement(By.id("status")).text }

            // Switching back to Failure step returns to the Fail step.
            driver.findElement(By.id("jump-failure")).click()
            assertTrue(driver.findElement(By.id("status")).text.contains("Fail")) { driver.findElement(By.id("status")).text }

            // Next navigates to the second failed test.
            driver.findElement(By.id("next-failure")).click()
            assertEquals("2 / 2", driver.findElement(By.id("failure-counter")).text)
            assertTrue(driver.findElement(By.id("query-text")).text.contains("data.billing_test.test_limit"))

            // Previous navigates back to the first failed test.
            driver.findElement(By.id("prev-failure")).click()
            assertEquals("1 / 2", driver.findElement(By.id("failure-counter")).text)

            // Filtering narrows the list; clearing restores both failed rules.
            driver.findElement(By.id("failure-filter")).sendKeys("billing")
            driver.findElement(By.id("apply-filter")).click()
            val filteredItems = driver.findElements(By.cssSelector(".failure-item"))
            assertEquals(1, filteredItems.size)
            assertTrue(filteredItems.single().text.contains("test_limit"))
            driver.findElement(By.id("clear-filter")).click()
            assertEquals(2, driver.findElements(By.cssSelector(".failure-item")).size)

            // Clicking Edit exposes the Test tool so the user can test a fix against the full suite.
            driver.findElement(By.id("edit")).click()
            driver.findElement(By.id("tool-test")).click()
            val toolSummary = driver.findElement(By.id("tool-summary")).text
            assertTrue("FAIL: 2/" in toolSummary) { toolSummary }

            // Continue test run ends the session with SessionDecision.CONTINUE.
            driver.findElement(By.id("continue-run")).click()
            assertEquals(SessionDecision.CONTINUE, session.awaitDecision())
        }
    }

    @Test
    fun `clicking Run rest of suite resolves awaitDecision with WAIT_FOR_SUITE`() {
        DebugSession.start(rego, files, "data.authz_test.test_denied", "data.authz_test.test_denied", "authz_test.rego", allowWaitForSuite = true).use { session ->
            val driver = DatastarWebDriver(session.handler)
            driver.get("/")
            driver.findElement(By.id("wait-for-suite")).click()
            assertEquals(SessionDecision.WAIT_FOR_SUITE, session.awaitDecision())
        }
    }

    @Test
    fun `FailedTest extracts hints for errors, table cases, and trace-free failures`() {
        val errorResult = TestResult(
            Location("math_test.rego", 4, 1, "test_div"),
            "data.math_test",
            "test_div",
            Outcome.ERROR,
            1.milliseconds,
            RegoException(RegoException.BUILTIN, "div: divide by zero", Location("math_test.rego", 5, 5, "1 / 0")),
            "",
            emptyList(),
            emptyList(),
        )
        val errorFailed = FailedTest.from(errorResult)
        assertEquals("ERROR", errorFailed.outcome)
        assertEquals("math_test.rego:4", errorFailed.location)
        assertTrue(errorFailed.reason.contains("divide by zero")) { errorFailed.reason }

        val casesResult = TestResult(
            Location("cases_test.rego", 3, 1, "test_roles"),
            "data.cases_test",
            "test_roles",
            Outcome.FAIL,
            1.milliseconds,
            null,
            "",
            emptyList(),
            listOf(
                TestCase("admin", true, emptyList()),
                TestCase("viewer", false, emptyList()),
                TestCase("guest", false, emptyList()),
            ),
        )
        val casesFailed = FailedTest.from(casesResult)
        assertEquals("2/3 cases failed: viewer, guest", casesFailed.reason)

        val plainResult = TestResult(null, "data.plain_test", "test_false", Outcome.FAIL, 1.milliseconds, null, "", emptyList(), emptyList())
        val plainFailed = FailedTest.from(plainResult)
        assertEquals("", plainFailed.location)
        assertEquals("Evaluated to false or undefined", plainFailed.reason)
        assertFalse(plainFailed.matches("nonexistent"))
    }

    @Test
    fun `debug and debugSuite open the browser callback and stop cleanly after continue`() {
        val (failures, summary) = runSuite()
        val opened = ArrayList<URI>()
        val continueAt: (URI) -> Unit = { uri ->
            opened += uri
            java.net.http.HttpClient.newHttpClient().send(
                java.net.http.HttpRequest.newBuilder(uri.resolve("/_continue"))
                    .POST(java.net.http.HttpRequest.BodyPublishers.noBody())
                    .build(),
                java.net.http.HttpResponse.BodyHandlers.discarding(),
            )
        }
        val pool = Executors.newSingleThreadExecutor()
        try {
            pool.submit {
                DebugSession.debug(rego, files, "data.authz_test.test_denied", "data.authz_test.test_denied", "authz_test.rego", continueAt)
            }.get(10, TimeUnit.SECONDS)
            pool.submit {
                DebugSession.debugSuite(rego, files, failures, summary, continueAt)
            }.get(10, TimeUnit.SECONDS)
            assertEquals(2, opened.size)
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `headless browser loads the multi-failure session with no console errors and toggles the failed rules panel`(@TempDir storage: File) {
        val (failures, summary) = runSuite()
        DebugSession.startSuite(rego, files, failures, summary).use { session ->
            val browser = Browser(storage)
            browser.load(session.uri.toString())
            browser.eval("const probe = document.createElement('div'); probe.id = 'datastar-probe'; probe.hidden = true; probe.setAttribute('data-init', \"el.dataset.started = 'true'\"); document.body.append(probe)")
            browser.waitUntil("document.getElementById('datastar-probe').dataset.started === 'true'")

            assertEquals("true", browser.text("getComputedStyle(document.getElementById('failed-tests-panel')).display !== 'none'"))
            browser.eval("document.getElementById('toggle-failures').click()")
            browser.waitUntil("getComputedStyle(document.getElementById('failed-tests-panel')).display === 'none'")
            browser.eval("document.getElementById('toggle-failures').click()")
            browser.waitUntil("getComputedStyle(document.getElementById('failed-tests-panel')).display !== 'none'")

            // Stepping back via Datastar works inside the session shell with no console errors.
            val before = browser.text("document.getElementById('status').textContent")
            browser.eval("document.getElementById('step_back').click()")
            browser.waitUntil("document.getElementById('status').textContent !== '${before.replace("'", "\\'")}'")

            assertEquals("", browser.errors())
            assertEquals("", browser.console())
        }
    }
}
