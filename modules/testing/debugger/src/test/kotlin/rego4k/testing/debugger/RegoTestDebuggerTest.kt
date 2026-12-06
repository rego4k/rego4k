package rego4k.testing.debugger

import org.http4k.core.Method.GET
import org.http4k.core.Method.POST
import org.http4k.core.Request
import org.http4k.core.Status.Companion.OK
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.DynamicContainer
import org.junit.jupiter.api.DynamicNode
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.Test
import org.junit.platform.engine.ConfigurationParameters
import org.junit.platform.engine.DiscoveryFilter
import org.junit.platform.engine.DiscoverySelector
import org.junit.platform.engine.EngineDiscoveryRequest
import org.junit.platform.engine.EngineExecutionListener
import org.junit.platform.engine.ExecutionRequest
import org.junit.platform.engine.TestDescriptor
import org.junit.platform.engine.TestExecutionResult
import org.junit.platform.engine.UniqueId
import org.junit.platform.engine.discovery.DiscoverySelectors
import org.junit.platform.engine.reporting.OutputDirectoryProvider
import org.junit.platform.engine.reporting.ReportEntry
import org.junit.platform.engine.support.store.Namespace
import org.junit.platform.engine.support.store.NamespacedHierarchicalStore
import org.opentest4j.AssertionFailedError
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.bundles.files.DataFile
import rego4k.bundles.files.DataFileName
import rego4k.debugger.server.DebugSession
import rego4k.re2.Re2Engine
import rego4k.stdlib.stdlib
import rego4k.testing.Outcome
import rego4k.testing.TestResult
import rego4k.testing.TestRunner
import rego4k.testing.junit.RegoTestFailureHandler
import rego4k.testing.junit.RegoTestSuite
import rego4k.testing.junit.RegoTests
import rego4k.testing.junit.engine.RegoTestEngine
import java.net.URI
import java.nio.file.Path
import java.util.Optional
import java.util.ServiceLoader
import kotlin.time.Duration.Companion.milliseconds

class RegoTestDebuggerTest {
    private val rego = Rego(Builtins.Pure.stdlib(Re2Engine))
    private val bundle = Bundle(
        modules = mapOf(
            RegoFileName("authz_test.rego") to RegoFile(
                """
                package authz_test

                test_admin if {
                    "admin" in data.roles
                }

                test_denied if {
                    "root" in data.roles
                }
                """.trimIndent(),
            ),
        ),
        dataFiles = mapOf(DataFileName("data.json") to listOf(DataFile("""{"roles": ["admin"]}"""))),
    )
    private val failedResult = TestResult(null, "data.authz_test", "test_denied", Outcome.FAIL, 1.milliseconds, null, "", emptyList(), emptyList())
    private val otherFailedResult = TestResult(null, "data.authz_test", "test_admin", Outcome.FAIL, 1.milliseconds, null, "", emptyList(), emptyList())

    @Test
    fun `ServiceLoader discovers RegoTestDebugger as a RegoTestFailureHandler`() {
        val handlers = ServiceLoader.load(RegoTestFailureHandler::class.java).toList()
        assertTrue(handlers.any { it is RegoTestDebugger }, "found handlers: $handlers")
    }

    @Test
    fun `env var controls whether the debugger launches`() {
        for (off in listOf(null, "", "   ", "false", "FALSE", "0")) {
            val debugger = RegoTestDebugger(env = { off })
            assertFalse(debugger.shouldDebug(failedResult), "value: $off")
        }
        for (on in listOf("true", "TRUE", "1")) {
            val debugger = RegoTestDebugger(env = { on })
            assertTrue(debugger.shouldDebug(failedResult), "value: $on")
            assertTrue(debugger.shouldDebug(otherFailedResult), "value: $on")
        }
        val filtered = RegoTestDebugger(env = { "test_denied" })
        assertTrue(filtered.shouldDebug(failedResult))
        assertFalse(filtered.shouldDebug(otherFailedResult))
    }

    @Test
    fun `a custom env var name overrides the default`() {
        val debugger = RegoTestDebugger(envVar = "MY_CUSTOM_DEBUG", env = { if (it == "MY_CUSTOM_DEBUG") "1" else null })
        assertTrue(debugger.shouldDebug(failedResult))
    }

    @Test
    fun `DebugSession serves the failed test already started and resumes on continue`() {
        DebugSession.start(rego, RegoTestDebugger.sourceFiles(rego, bundle), failedResult.fullName, failedResult.fullName).use { session ->
            assertTrue(session.uri.port > 0)
            val page = session.handler(Request(GET, "/"))
            assertEquals(OK, page.status)
            val body = page.bodyString()
            assertTrue("Failed test: data.authz_test.test_denied" in body)
            assertTrue("Continue test run" in body)
            assertTrue("Paused at step" in body || "data.authz_test.test_denied" in body)

            val resume = session.handler(Request(POST, "/_continue"))
            assertEquals(OK, resume.status)
            session.awaitDone()
        }
    }

    @Test
    fun `RegoTests junit invokes RegoTestDebugger on failure when enabled`() {
        val opened = ArrayList<URI>()
        val debugger = RegoTestDebugger(
            envVar = "CUSTOM_DEBUG",
            env = { if (it == "CUSTOM_DEBUG") "true" else null },
            openBrowser = { opened += it },
            waitForClose = { session, _ -> session.handler(Request(POST, "/_continue")) },
        )
        val tests = flatten(RegoTests.junit(TestRunner(rego, traced = true), bundle, onFailure = debugger))
        tests.single { it.displayName == "test_admin" }.executable.execute()
        assertTrue(opened.isEmpty(), "passing test must not open debugger")

        val failing = tests.single { it.displayName == "test_denied" }
        try {
            failing.executable.execute()
        } catch (_: AssertionFailedError) {
            // Expected failure.
        }
        assertEquals(1, opened.size)
    }

    @Test
    fun `RegoTestEngine invokes RegoTestDebugger on failure when enabled`() {
        openedInSuite.clear()
        suiteActive = true
        try {
            val engine = RegoTestEngine()
            val id = UniqueId.forEngine(RegoTestEngine.ENGINE_ID)
            val root = engine.discover(request(DiscoverySelectors.selectClass(DebuggedSuite::class.java)), id)
            val output = object : OutputDirectoryProvider {
                override fun getRootDirectory(): Path = Path.of(".")
                override fun createOutputDirectory(testDescriptor: TestDescriptor): Path = Path.of(".")
            }
            engine.execute(ExecutionRequest.create(root, NOOP_LISTENER, EMPTY_CONFIG, output, NamespacedHierarchicalStore<Namespace>(null)))
            assertEquals(1, openedInSuite.size)
        } finally {
            suiteActive = false
        }
    }

    class DebuggedSuite : RegoTestSuite {
        override val rego = Rego(Builtins.Pure.stdlib(Re2Engine))
        override val bundle
            get() = if (suiteActive) Bundle(
                modules = mapOf(
                    RegoFileName("s_test.rego") to RegoFile("package s_test\ntest_ok if true\ntest_bad if false"),
                ),
            ) else Bundle()
        override val failureHandler = RegoTestDebugger(
            envVar = "SUITE_DEBUG",
            env = { if (it == "SUITE_DEBUG") "test_bad" else null },
            openBrowser = { openedInSuite += it },
            waitForClose = { session, _ -> session.handler(Request(POST, "/_continue")) },
        )
    }

    private fun flatten(nodes: List<DynamicNode>): List<DynamicTest> = nodes.flatMap { node ->
        when (node) {
            is DynamicContainer -> flatten(node.children.toList())
            is DynamicTest -> listOf(node)
            else -> emptyList()
        }
    }

    private fun request(vararg selectors: DiscoverySelector) = object : EngineDiscoveryRequest {
        override fun <T : DiscoverySelector> getSelectorsByType(selectorType: Class<T>): List<T> = selectors.filterIsInstance(selectorType)
        override fun <T : DiscoveryFilter<*>> getFiltersByType(filterType: Class<T>): List<T> = emptyList()
        override fun getConfigurationParameters(): ConfigurationParameters = EMPTY_CONFIG
    }

    private companion object {
        @Volatile var suiteActive = false
        val openedInSuite = ArrayList<URI>()

        val EMPTY_CONFIG = object : ConfigurationParameters {
            override fun get(key: String): Optional<String> = Optional.empty()
            override fun getBoolean(key: String): Optional<Boolean> = Optional.empty()
            @Deprecated("Deprecated in JUnit Platform")
            override fun size(): Int = 0
            override fun keySet(): Set<String> = emptySet()
        }

        val NOOP_LISTENER = object : EngineExecutionListener {
            override fun dynamicTestRegistered(testDescriptor: TestDescriptor) {}
            override fun executionSkipped(testDescriptor: TestDescriptor, reason: String) {}
            override fun executionStarted(testDescriptor: TestDescriptor) {}
            override fun executionFinished(testDescriptor: TestDescriptor, testExecutionResult: TestExecutionResult) {}
            override fun reportingEntryPublished(testDescriptor: TestDescriptor, entry: ReportEntry) {}
        }
    }
}
