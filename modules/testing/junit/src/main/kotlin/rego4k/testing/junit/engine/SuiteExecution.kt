package rego4k.testing.junit.engine

import org.junit.platform.engine.EngineExecutionListener
import org.junit.platform.engine.ExecutionRequest
import org.junit.platform.engine.TestDescriptor
import org.junit.platform.engine.TestExecutionResult
import org.opentest4j.AssertionFailedError
import rego4k.Rego
import rego4k.ast.terms.text
import rego4k.testing.Outcome
import rego4k.testing.RegoTestRunner
import rego4k.testing.TestCase
import rego4k.testing.TestResult
import rego4k.testing.junit.RegoTestFailureHandler
import rego4k.testing.junit.RegoTestSuite
import rego4k.testing.reports.PrettyReport
import rego4k.values.Value
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/** Compiles each discovered [SuiteDescriptor] once, runs its rules in parallel, and reports results to JUnit. */
object SuiteExecution {
    /** Executes every [SuiteDescriptor] below the root of [request]. */
    fun execute(request: ExecutionRequest) {
        val listener = request.engineExecutionListener
        val root = request.rootTestDescriptor
        listener.executionStarted(root)
        root.children.filterIsInstance<SuiteDescriptor>().forEach { executeSuite(it, listener) }
        listener.executionFinished(root, TestExecutionResult.successful())
    }

    private fun executeSuite(suite: SuiteDescriptor, listener: EngineExecutionListener) {
        listener.executionStarted(suite)
        val config = suite.suite
        val rules = suite.rules
        if (suite.error != null || config == null || rules == null) {
            listener.executionFinished(suite, TestExecutionResult.failed(suite.error))
            return
        }
        val (policy, data) = try {
            config.rego.compileModules(rules.modules) to config.bundle.data(config.rego)
        } catch (e: Throwable) {
            listener.executionFinished(suite, TestExecutionResult.failed(e))
            return
        }
        val packages = suite.children.filterIsInstance<PackageDescriptor>()
        packages.forEach(listener::executionStarted)
        val runner = RegoTestRunner(config.rego, config.filter, config.strictBuiltinErrors, config.traced, config.parallel)
        val failureHandler = config.failureHandler
        val lock = Any()
        val outcome = try {
            val allRules = packages.flatMap { it.children.filterIsInstance<RuleDescriptor>() }
            val results = arrayOfNulls<TestResult>(allRules.size)
            val indexed = allRules.mapIndexed { index, rule -> index to rule }
            val (skipped, runnable) = indexed.partition { (_, rule) -> rule.test.skipped }
            skipped.forEach { (index, rule) ->
                results[index] = runner.run(policy, rule.test, data)
                listener.executionSkipped(rule, "${rule.test.document.text()} is a todo_test_")
            }
            runnable.forEachParallel(config.parallel) { (index, rule) ->
                results[index] = executeRule(rule, config, runner, policy, data, failureHandler, listener, lock)
            }
            failureHandler.onSuiteFinished(config.rego, config.bundle, results.filterNotNull())
            TestExecutionResult.successful()
        } catch (e: Throwable) {
            TestExecutionResult.failed(e)
        }
        packages.forEach { listener.executionFinished(it, TestExecutionResult.successful()) }
        listener.executionFinished(suite, outcome)
    }

    private fun executeRule(
        rule: RuleDescriptor,
        suite: RegoTestSuite,
        runner: RegoTestRunner,
        policy: Rego.Policy,
        data: Value,
        failureHandler: RegoTestFailureHandler,
        listener: EngineExecutionListener,
        lock: Any,
    ): TestResult? {
        synchronized(lock) { listener.executionStarted(rule) }
        val result = try {
            runner.run(policy, rule.test, data)
        } catch (e: Throwable) {
            synchronized(lock) { listener.executionFinished(rule, TestExecutionResult.failed(e)) }
            return null
        }
        if (result.outcome == Outcome.FAIL || result.outcome == Outcome.ERROR) {
            failureHandler.onFailure(suite.rego, suite.bundle, result)
        }
        synchronized(lock) {
            if (result.cases.isNotEmpty()) {
                result.cases.forEach { reportCase(rule, result, it, listener) }
                listener.executionFinished(rule, TestExecutionResult.successful())
            } else {
                val outcome = when (result.outcome) {
                    Outcome.PASS -> TestExecutionResult.successful()
                    else -> TestExecutionResult.failed(AssertionFailedError(report(result)))
                }
                listener.executionFinished(rule, outcome)
            }
        }
        return result
    }

    private fun reportCase(parent: TestDescriptor, result: TestResult, case: TestCase, listener: EngineExecutionListener) {
        val child = TestCaseDescriptor(parent.uniqueId.append("case", case.name), case, parent.source.orElse(null))
        parent.addChild(child)
        listener.dynamicTestRegistered(child)
        listener.executionStarted(child)
        if (case.cases.isNotEmpty()) {
            case.cases.forEach { reportCase(child, result, it, listener) }
            listener.executionFinished(child, TestExecutionResult.successful())
        } else {
            val outcome = if (case.passed) TestExecutionResult.successful()
            else TestExecutionResult.failed(AssertionFailedError("${case.name}: FAIL\n${report(result)}"))
            listener.executionFinished(child, outcome)
        }
    }

    private fun <T> List<T>.forEachParallel(threads: Int, action: (T) -> Unit) {
        if (threads == 1 || size <= 1) return forEach(action)
        val pool = Executors.newFixedThreadPool(minOf(threads, size))
        try {
            map { pool.submit { action(it) } }.forEach { future ->
                try { future.get() } catch (e: ExecutionException) { throw e.cause ?: e }
            }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun report(result: TestResult) = PrettyReport.text(listOf(result), verbose = true)
}
