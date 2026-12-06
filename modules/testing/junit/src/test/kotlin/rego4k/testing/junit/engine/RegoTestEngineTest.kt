package rego4k.testing.junit.engine

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.platform.engine.ConfigurationParameters
import org.junit.platform.engine.DiscoveryFilter
import org.junit.platform.engine.DiscoverySelector
import org.junit.platform.engine.EngineDiscoveryRequest
import org.junit.platform.engine.EngineExecutionListener
import org.junit.platform.engine.ExecutionRequest
import org.junit.platform.engine.TestDescriptor
import org.junit.platform.engine.TestEngine
import org.junit.platform.engine.TestExecutionResult
import org.junit.platform.engine.UniqueId
import org.junit.platform.engine.discovery.DiscoverySelectors
import org.junit.platform.engine.reporting.OutputDirectoryProvider
import org.junit.platform.engine.reporting.ReportEntry
import org.junit.platform.engine.support.descriptor.FileSource
import org.junit.platform.engine.support.store.Namespace
import org.junit.platform.engine.support.store.NamespacedHierarchicalStore
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.builtins.str
import rego4k.bundles.Bundle
import rego4k.re2.Re2Engine
import rego4k.stdlib.stdlib
import rego4k.testing.files.PolicyFiles
import rego4k.testing.junit.RegoTestSuite
import rego4k.types.Type
import rego4k.values.Bool
import java.io.File
import java.nio.file.Path
import java.util.Optional
import java.util.ServiceLoader
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** A public suite that Gradle's JUnit Platform runner discovers and runs automatically through `ServiceLoader`. */
@Suppress("unused")
class PassingPolicySuite : RegoTestSuite {
    override val rego = Rego(Builtins.Pure.stdlib(Re2Engine))
    override val bundle = PolicyFiles.read(Path.of("src/test/kotlin/rego4k/testing/junit/policies/passing"))
}

class RegoTestEngineTest {
    private val engine = RegoTestEngine()
    private val engineId = UniqueId.forEngine(RegoTestEngine.ENGINE_ID)

    @Test
    fun `ServiceLoader discovers RegoTestEngine with id rego4k`() {
        val ids = ServiceLoader.load(TestEngine::class.java).map { it.id }
        assertTrue(RegoTestEngine.ENGINE_ID in ids, "found engines: $ids")
    }

    @Test
    fun `discover builds descriptors with file positions without evaluating tests`() = withActive(LazySuite::class.java) {
        evaluated.set(false)
        val root = engine.discover(request(DiscoverySelectors.selectClass(LazySuite::class.java)), engineId)
        assertFalse(evaluated.get(), "discover must not evaluate tests")
        val rule = root.descendants.filterIsInstance<RuleDescriptor>().single()
        assertEquals("test_lazy", rule.displayName)
        val source = rule.source.get() as FileSource
        assertEquals(File("lazy_test.rego").absoluteFile, source.file)
        assertEquals(2, source.position.get().line)

        val listener = execute(root)
        assertTrue(evaluated.get())
        assertEquals(TestExecutionResult.Status.SUCCESSFUL, listener.finished[rule.uniqueId]?.status)
    }

    @Test
    fun `execute reports failures with trace, dynamic test cases and skipped tests`() = withActive(FailingSuite::class.java) {
        val root = engine.discover(request(DiscoverySelectors.selectClass(FailingSuite::class.java)), engineId)
        val listener = execute(root)

        val outcomes = listener.outcomesByPath()
        assertEquals("FAIL: src/test/kotlin/rego4k/testing/junit/policies/failing/failing_test.rego:3:", outcomes["data.failing_test/test_fails"])
        assertEquals("FAIL: src/test/kotlin/rego4k/testing/junit/policies/failing/failing_test.rego:8:", outcomes["data.failing_test/test_error"])
        assertEquals("PASS", outcomes["data.failing_test/test_cases/one"])
        assertEquals("FAIL: two: FAIL", outcomes["data.failing_test/test_cases/two"])
        assertEquals("SKIPPED", outcomes["data.failing_test/todo_test_later"])

        val failedMessage = listener.finished.entries.first { it.key.segments.last().value == "test_fails" }.value.throwable.get().message!!
        assertTrue(failedMessage.contains("  checked\n")) { failedMessage }
        assertTrue(failedMessage.contains("| | Fail 1 = 2")) { failedMessage }
    }

    @Test
    fun `execute runs tests in parallel`() = withActive(ParallelSuite::class.java) {
        parallelLatch = CountDownLatch(1)
        val root = engine.discover(request(DiscoverySelectors.selectClass(ParallelSuite::class.java)), engineId)
        val listener = execute(root)

        val rules = root.descendants.filterIsInstance<RuleDescriptor>()
        assertEquals(listOf("test_first", "test_second"), rules.map { it.displayName })
        assertTrue(rules.all { listener.finished[it.uniqueId]?.status == TestExecutionResult.Status.SUCCESSFUL })
    }

    @Test
    fun `a UniqueIdSelector discovers and runs only the selected rule`() = withActive(FailingSuite::class.java) {
        val selected = engineId
            .append("suite", FailingSuite::class.java.name)
            .append("package", "data.failing_test")
            .append("rule", "test_fails")
        val root = engine.discover(request(DiscoverySelectors.selectUniqueId(selected)), engineId)
        assertEquals(listOf("test_fails"), root.descendants.filterIsInstance<RuleDescriptor>().map { it.displayName })

        val listener = execute(root)
        assertEquals(TestExecutionResult.Status.FAILED, listener.finished[selected]?.status)
    }

    @Test
    fun `a Kotlin object suite runs cleanly`() = withActive(ObjectSuite::class.java) {
        val root = engine.discover(request(DiscoverySelectors.selectClass(ObjectSuite::class.java)), engineId)
        val listener = execute(root)
        val rule = root.descendants.filterIsInstance<RuleDescriptor>().single()
        assertEquals(TestExecutionResult.Status.SUCCESSFUL, listener.finished[rule.uniqueId]?.status)
    }

    @Test
    fun `parse and compile errors fail the suite descriptor during execute`() {
        for (suiteClass in listOf(ParseErrorSuite::class.java, CompileErrorSuite::class.java)) {
            withActive(suiteClass) {
                val root = engine.discover(request(DiscoverySelectors.selectClass(suiteClass)), engineId)
                val suite = root.children.single()
                val listener = execute(root)
                assertEquals(TestExecutionResult.Status.FAILED, listener.finished[suite.uniqueId]?.status, suiteClass.simpleName)
            }
        }
    }

    @Test
    fun `discover ignores non-suite and private classes`() {
        val root = engine.discover(
            request(DiscoverySelectors.selectClass(RegoTestEngineTest::class.java), DiscoverySelectors.selectClass(PrivateSuite::class.java)),
            engineId,
        )
        assertTrue(root.children.isEmpty())
    }

    class LazySuite : RegoTestSuite {
        override val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtin.Impure("test.mark", Type.anyFunction(0)) {
            evaluated.set(true)
            Bool.TRUE
        })
        override val bundle get() = if (active == javaClass) Bundle(
            modules = mapOf(RegoFileName("lazy_test.rego") to RegoFile("package lazy_test\ntest_lazy if test.mark()")),
        ) else Bundle()
    }

    class FailingSuite : RegoTestSuite {
        override val rego = Rego(Builtins.Pure.stdlib(Re2Engine))
        override val bundle get() = if (active == javaClass) PolicyFiles.read(Path.of("src/test/kotlin/rego4k/testing/junit/policies/failing")) else Bundle()
    }

    class ParallelSuite : RegoTestSuite {
        override val parallel = 2
        override val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtin.Impure("test.sync", Type.anyFunction(1)) { args ->
            when (args.str(0)) {
                "first" -> Bool(parallelLatch.await(5, TimeUnit.SECONDS))
                "second" -> {
                    parallelLatch.countDown()
                    Bool.TRUE
                }
                else -> Bool.FALSE
            }
        })
        override val bundle get() = if (active == javaClass) Bundle(
            modules = mapOf(
                RegoFileName("parallel_test.rego") to RegoFile(
                    """
                    package parallel_test
                    test_first if test.sync("first")
                    test_second if test.sync("second")
                    """.trimIndent(),
                ),
            ),
        ) else Bundle()
    }

    object ObjectSuite : RegoTestSuite {
        override val rego = Rego(Builtins.Pure.stdlib(Re2Engine))
        override val bundle get() = if (active == javaClass) Bundle(
            modules = mapOf(RegoFileName("obj_test.rego") to RegoFile("package obj_test\ntest_ok if true")),
        ) else Bundle()
    }

    class ParseErrorSuite : RegoTestSuite {
        override val rego = Rego(Builtins.Pure.stdlib(Re2Engine))
        override val bundle get() = if (active == javaClass) Bundle(
            modules = mapOf(RegoFileName("bad_test.rego") to RegoFile("package bad_test\ntest_bad if {")),
        ) else Bundle()
    }

    class CompileErrorSuite : RegoTestSuite {
        override val rego = Rego(Builtins.Pure.stdlib(Re2Engine))
        override val bundle get() = if (active == javaClass) Bundle(
            modules = mapOf(RegoFileName("bad_test.rego") to RegoFile("package bad_test\ntest_bad if { x == y }")),
        ) else Bundle()
    }

    private class PrivateSuite : RegoTestSuite {
        override val rego = Rego(Builtins.Pure.stdlib(Re2Engine))
        override val bundle = Bundle(modules = mapOf(RegoFileName("p_test.rego") to RegoFile("package p_test\ntest_p if true")))
    }

    private class RecordingListener : EngineExecutionListener {
        val finished = ConcurrentHashMap<UniqueId, TestExecutionResult>()
        val skipped = ConcurrentHashMap<UniqueId, String>()
        val descriptors = ConcurrentHashMap<UniqueId, TestDescriptor>()

        override fun dynamicTestRegistered(testDescriptor: TestDescriptor) {
            descriptors[testDescriptor.uniqueId] = testDescriptor
        }

        override fun executionSkipped(testDescriptor: TestDescriptor, reason: String) {
            descriptors[testDescriptor.uniqueId] = testDescriptor
            skipped[testDescriptor.uniqueId] = reason
        }

        override fun executionStarted(testDescriptor: TestDescriptor) {
            descriptors[testDescriptor.uniqueId] = testDescriptor
        }

        override fun executionFinished(testDescriptor: TestDescriptor, testExecutionResult: TestExecutionResult) {
            descriptors[testDescriptor.uniqueId] = testDescriptor
            finished[testDescriptor.uniqueId] = testExecutionResult
        }

        override fun reportingEntryPublished(testDescriptor: TestDescriptor, entry: ReportEntry) {}

        fun outcomesByPath(): Map<String, String> {
            val result = LinkedHashMap<String, String>()
            for ((id, desc) in descriptors) {
                if (desc.type != TestDescriptor.Type.TEST) continue
                val path = id.segments.drop(2).joinToString("/") { it.value }
                result[path] = when {
                    skipped.containsKey(id) -> "SKIPPED"
                    finished[id]?.status == TestExecutionResult.Status.SUCCESSFUL -> "PASS"
                    else -> "FAIL: ${finished[id]?.throwable?.orElse(null)?.message?.lines()?.first()}"
                }
            }
            return result
        }
    }

    private fun execute(root: TestDescriptor): RecordingListener {
        val listener = RecordingListener()
        val output = object : OutputDirectoryProvider {
            override fun getRootDirectory(): Path = Path.of(".")
            override fun createOutputDirectory(testDescriptor: TestDescriptor): Path = Path.of(".")
        }
        engine.execute(ExecutionRequest.create(root, listener, EMPTY_CONFIG, output, NamespacedHierarchicalStore<Namespace>(null)))
        return listener
    }

    private fun request(vararg selectors: DiscoverySelector) = object : EngineDiscoveryRequest {
        override fun <T : DiscoverySelector> getSelectorsByType(selectorType: Class<T>): List<T> =
            selectors.filterIsInstance(selectorType)

        override fun <T : DiscoveryFilter<*>> getFiltersByType(filterType: Class<T>): List<T> = emptyList()
        override fun getConfigurationParameters(): ConfigurationParameters = EMPTY_CONFIG
    }

    private fun withActive(suiteClass: Class<out RegoTestSuite>, block: () -> Unit) {
        active = suiteClass
        try {
            block()
        } finally {
            active = null
        }
    }

    private companion object {
        @Volatile var active: Class<out RegoTestSuite>? = null
        val evaluated = AtomicBoolean(false)
        @Volatile var parallelLatch = CountDownLatch(1)

        val EMPTY_CONFIG = object : ConfigurationParameters {
            override fun get(key: String): Optional<String> = Optional.empty()
            override fun getBoolean(key: String): Optional<Boolean> = Optional.empty()
            @Deprecated("Deprecated in JUnit Platform")
            override fun size(): Int = 0
            override fun keySet(): Set<String> = emptySet()
        }
    }
}
