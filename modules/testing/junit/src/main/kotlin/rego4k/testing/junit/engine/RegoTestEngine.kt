package rego4k.testing.junit.engine

import org.junit.platform.commons.support.ReflectionSupport
import org.junit.platform.engine.EngineDiscoveryRequest
import org.junit.platform.engine.EngineExecutionListener
import org.junit.platform.engine.ExecutionRequest
import org.junit.platform.engine.TestDescriptor
import org.junit.platform.engine.TestEngine
import org.junit.platform.engine.TestExecutionResult
import org.junit.platform.engine.UniqueId
import org.junit.platform.engine.discovery.ClassSelector
import org.junit.platform.engine.discovery.ClasspathRootSelector
import org.junit.platform.engine.discovery.PackageSelector
import org.junit.platform.engine.discovery.UniqueIdSelector
import org.junit.platform.engine.support.descriptor.EngineDescriptor
import org.opentest4j.AssertionFailedError
import rego4k.Rego
import rego4k.ast.terms.text
import rego4k.testing.Outcome
import rego4k.testing.RegoTestRunner
import rego4k.testing.TestCase
import rego4k.testing.TestResult
import rego4k.testing.reports.PrettyReport
import rego4k.testing.rules.TestRules
import rego4k.values.Value
import java.lang.reflect.Modifier
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/**
 * The JUnit Platform [TestEngine] of rego4k (ID `rego4k`). JUnit discovers it through `ServiceLoader` when
 * `rego4k-testing-junit` is on the test classpath.
 *
 * The engine discovers concrete [RegoTestSuite] classes and objects:
 * - During [discover], it parses the Rego modules and builds descriptors for each suite, package and test rule.
 * - During [execute], it compiles each suite one time and runs the selected rules in parallel (up to
 *   [RegoTestSuite.parallel] threads). Dynamic test cases (`test_sums[tc.note]`) register as child tests during
 *   execution.
 *
 * If the classpath has no [RegoTestSuite], [discover] returns an empty engine descriptor.
 */
class RegoTestEngine : TestEngine {
    override fun getId(): String = ENGINE_ID

    override fun discover(discoveryRequest: EngineDiscoveryRequest, uniqueId: UniqueId): TestDescriptor {
        val root = EngineDescriptor(uniqueId, "Rego")
        val uniqueIds = discoveryRequest.getSelectorsByType(UniqueIdSelector::class.java).map { it.uniqueId }
        val hasBroaderSelector =
            discoveryRequest.getSelectorsByType(ClassSelector::class.java).isNotEmpty() ||
                discoveryRequest.getSelectorsByType(PackageSelector::class.java).isNotEmpty() ||
                discoveryRequest.getSelectorsByType(ClasspathRootSelector::class.java).isNotEmpty()
        val suites = discoverSuiteClasses(discoveryRequest, uniqueId)
        for (suiteClass in suites) {
            val suite = discoverSuite(uniqueId, suiteClass)
            if (!hasBroaderSelector && uniqueIds.isNotEmpty()) prune(suite, uniqueIds)
            if (suite.children.isNotEmpty() || suite.error != null && matchesAny(suite.uniqueId, uniqueIds, hasBroaderSelector)) {
                root.addChild(suite)
            }
        }
        return root
    }

    override fun execute(request: ExecutionRequest) {
        val listener = request.engineExecutionListener
        val root = request.rootTestDescriptor
        listener.executionStarted(root)
        for (child in root.children) {
            if (child is SuiteDescriptor) executeSuite(child, listener)
        }
        listener.executionFinished(root, TestExecutionResult.successful())
    }

    @Suppress("UNCHECKED_CAST")
    private fun discoverSuiteClasses(request: EngineDiscoveryRequest, engineId: UniqueId): List<Class<out RegoTestSuite>> {
        val classes = LinkedHashSet<Class<out RegoTestSuite>>()
        for (selector in request.getSelectorsByType(ClassSelector::class.java)) {
            if (isSuiteClass(selector.javaClass)) classes += selector.javaClass as Class<out RegoTestSuite>
        }
        for (selector in request.getSelectorsByType(PackageSelector::class.java)) {
            ReflectionSupport.findAllClassesInPackage(selector.packageName, ::isSuiteClass) { true }
                .forEach { classes += it as Class<out RegoTestSuite> }
        }
        for (selector in request.getSelectorsByType(ClasspathRootSelector::class.java)) {
            ReflectionSupport.findAllClassesInClasspathRoot(selector.classpathRoot, ::isSuiteClass) { true }
                .forEach { classes += it as Class<out RegoTestSuite> }
        }
        for (selector in request.getSelectorsByType(UniqueIdSelector::class.java)) {
            val id = selector.uniqueId
            if (!id.hasPrefix(engineId)) continue
            val suiteName = id.segments.firstOrNull { it.type == SUITE_SEGMENT }?.value ?: continue
            val loaded = ReflectionSupport.tryToLoadClass(suiteName).toOptional().orElse(null)
            if (loaded != null && isSuiteClass(loaded)) classes += loaded as Class<out RegoTestSuite>
        }
        return classes.sortedBy { it.name }
    }

    private fun discoverSuite(engineId: UniqueId, suiteClass: Class<out RegoTestSuite>): SuiteDescriptor {
        val suiteId = engineId.append(SUITE_SEGMENT, suiteClass.name)
        val suite = try {
            instantiate(suiteClass)
        } catch (e: Throwable) {
            return SuiteDescriptor(suiteId, suiteClass, suite = null, rules = null, error = e)
        }
        val rules = try {
            if (suite.bundle.manifest != null) suite.bundle.parse(suite.rego)
            val runner = RegoTestRunner(suite.rego, suite.filter, suite.strictBuiltinErrors, suite.traced, suite.parallel)
            TestRules(runner.parse(suite.bundle.modules))
        } catch (e: Throwable) {
            return SuiteDescriptor(suiteId, suiteClass, suite = suite, rules = null, error = e)
        }
        val descriptor = SuiteDescriptor(suiteId, suiteClass, suite = suite, rules = rules, error = null)
        val filter = suite.filter
        val tests = rules.tests.filter { filter == null || filter.containsMatchIn(it.document.text()) }
        for ((pkg, pkgTests) in tests.groupBy { it.pkg.text() }) {
            val pkgDescriptor = PackageDescriptor(suiteId.append(PACKAGE_SEGMENT, pkg), pkg, pkgTests.first().rule.location)
            for (test in pkgTests) {
                pkgDescriptor.addChild(RuleDescriptor(pkgDescriptor.uniqueId.append(RULE_SEGMENT, test.name), test))
            }
            descriptor.addChild(pkgDescriptor)
        }
        return descriptor
    }

    private fun executeSuite(suite: SuiteDescriptor, listener: EngineExecutionListener) {
        listener.executionStarted(suite)
        val config = suite.suite
        val rules = suite.rules
        if (suite.error != null || config == null || rules == null) {
            listener.executionFinished(suite, TestExecutionResult.failed(suite.error))
            return
        }
        val runner = RegoTestRunner(config.rego, config.filter, config.strictBuiltinErrors, config.traced, config.parallel)
        val (policy, data) = try {
            config.rego.compileModules(rules.modules) to config.bundle.data(config.rego)
        } catch (e: Throwable) {
            listener.executionFinished(suite, TestExecutionResult.failed(e))
            return
        }
        val packages = suite.children.filterIsInstance<PackageDescriptor>()
        packages.forEach(listener::executionStarted)
        val ruleDescriptors = packages.flatMap { it.children.filterIsInstance<RuleDescriptor>() }
        val lock = Any()
        try {
            runRules(ruleDescriptors, config.parallel) { rule -> executeRule(rule, runner, policy, data, listener, lock) }
            packages.forEach { listener.executionFinished(it, TestExecutionResult.successful()) }
            listener.executionFinished(suite, TestExecutionResult.successful())
        } catch (e: Throwable) {
            packages.forEach { listener.executionFinished(it, TestExecutionResult.successful()) }
            listener.executionFinished(suite, TestExecutionResult.failed(e))
        }
    }

    private fun runRules(rules: List<RuleDescriptor>, parallel: Int, run: (RuleDescriptor) -> Unit) {
        val runnable = rules.count { !it.test.skipped }
        if (parallel == 1 || runnable <= 1) {
            rules.forEach(run)
            return
        }
        val pool = Executors.newFixedThreadPool(minOf(parallel, runnable))
        try {
            val futures = rules.map { rule ->
                if (rule.test.skipped) {
                    run(rule)
                    null
                } else {
                    pool.submit(Callable { run(rule) })
                }
            }
            for (future in futures) {
                if (future == null) continue
                try {
                    future.get()
                } catch (e: ExecutionException) {
                    throw e.cause ?: e
                }
            }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun executeRule(
        rule: RuleDescriptor,
        runner: RegoTestRunner,
        policy: Rego.Policy,
        data: Value,
        listener: EngineExecutionListener,
        lock: Any,
    ) {
        if (rule.test.skipped) {
            synchronized(lock) { listener.executionSkipped(rule, "${rule.test.document.text()} is a todo_test_") }
            return
        }
        synchronized(lock) { listener.executionStarted(rule) }
        val result = try {
            runner.run(policy, rule.test, data)
        } catch (e: Throwable) {
            synchronized(lock) { listener.executionFinished(rule, TestExecutionResult.failed(e)) }
            return
        }
        synchronized(lock) {
            if (result.cases.isNotEmpty()) {
                result.cases.forEach { reportCase(rule, result, it, listener) }
                listener.executionFinished(rule, TestExecutionResult.successful())
            } else {
                when (result.outcome) {
                    Outcome.PASS -> listener.executionFinished(rule, TestExecutionResult.successful())
                    Outcome.SKIPPED -> listener.executionSkipped(rule, "${result.fullName} is a todo_test_")
                    Outcome.FAIL, Outcome.ERROR ->
                        listener.executionFinished(rule, TestExecutionResult.failed(AssertionFailedError(report(result))))
                }
            }
        }
    }

    private fun reportCase(parent: TestDescriptor, result: TestResult, case: TestCase, listener: EngineExecutionListener) {
        val child = TestCaseDescriptor(parent.uniqueId.append(CASE_SEGMENT, case.name), case, parent.source.orElse(null))
        parent.addChild(child)
        listener.dynamicTestRegistered(child)
        listener.executionStarted(child)
        if (case.cases.isNotEmpty()) {
            case.cases.forEach { reportCase(child, result, it, listener) }
            listener.executionFinished(child, TestExecutionResult.successful())
        } else if (case.passed) {
            listener.executionFinished(child, TestExecutionResult.successful())
        } else {
            listener.executionFinished(child, TestExecutionResult.failed(AssertionFailedError("${case.name}: FAIL\n${report(result)}")))
        }
    }

    private fun report(result: TestResult) = PrettyReport.text(listOf(result), verbose = true)

    private fun prune(suite: SuiteDescriptor, selected: List<UniqueId>) {
        if (selected.any { suite.uniqueId.hasPrefix(it) }) return
        for (pkg in suite.children.toList()) {
            if (selected.any { pkg.uniqueId.hasPrefix(it) }) continue
            for (rule in pkg.children.toList()) {
                if (selected.none { rule.uniqueId.hasPrefix(it) || it.hasPrefix(rule.uniqueId) }) {
                    pkg.removeChild(rule)
                }
            }
            if (pkg.children.isEmpty()) suite.removeChild(pkg)
        }
    }

    private fun matchesAny(id: UniqueId, selected: List<UniqueId>, hasBroaderSelector: Boolean): Boolean =
        hasBroaderSelector || selected.isEmpty() || selected.any { id.hasPrefix(it) || it.hasPrefix(id) }

    private fun instantiate(suiteClass: Class<out RegoTestSuite>): RegoTestSuite {
        val instance = suiteClass.declaredFields.firstOrNull { it.name == "INSTANCE" && Modifier.isStatic(it.modifiers) }
        if (instance != null) {
            instance.isAccessible = true
            return instance.get(null) as RegoTestSuite
        }
        val constructor = suiteClass.getDeclaredConstructor()
        constructor.isAccessible = true
        return constructor.newInstance()
    }

    private fun isSuiteClass(clazz: Class<*>): Boolean =
        RegoTestSuite::class.java.isAssignableFrom(clazz) &&
            Modifier.isPublic(clazz.modifiers) &&
            !clazz.isInterface &&
            !Modifier.isAbstract(clazz.modifiers) &&
            !clazz.isLocalClass &&
            !clazz.isAnonymousClass &&
            (clazz.enclosingClass == null || Modifier.isStatic(clazz.modifiers))

    companion object {
        const val ENGINE_ID = "rego4k"
        private const val SUITE_SEGMENT = "suite"
        private const val PACKAGE_SEGMENT = "package"
        private const val RULE_SEGMENT = "rule"
        private const val CASE_SEGMENT = "case"
    }
}
