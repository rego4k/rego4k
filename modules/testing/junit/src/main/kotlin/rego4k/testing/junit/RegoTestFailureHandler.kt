package rego4k.testing.junit

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.testing.TestResult
import java.util.ServiceLoader

/**
 * Called when a Rego test fails or gives an error in JUnit ([RegoTests.junit] or `RegoTestEngine`).
 *
 * Implementations registered in `META-INF/services/rego4k.testing.junit.RegoTestFailureHandler` load automatically
 * through [discovered], so adding a module such as `rego4k-testing-debugger` to the test classpath requires no extra
 * boilerplate.
 */
interface RegoTestFailureHandler {
    /** Handles the failed or errored [result] from evaluating [bundle] with [rego]. */
    fun onFailure(rego: Rego, bundle: Bundle, result: TestResult)

    /** Handles the complete [results] after a test suite finishes evaluating [bundle] with [rego]. */
    fun onSuiteFinished(rego: Rego, bundle: Bundle, results: List<TestResult>) {}

    companion object {
        /** A handler that does nothing. */
        val NONE = object : RegoTestFailureHandler {
            override fun onFailure(rego: Rego, bundle: Bundle, result: TestResult) {}
        }

        /** All handlers registered through `ServiceLoader`, combined in discovery order. */
        fun discovered(): RegoTestFailureHandler {
            val handlers = ServiceLoader.load(RegoTestFailureHandler::class.java).toList()
            if (handlers.isEmpty()) return NONE
            return object : RegoTestFailureHandler {
                override fun onFailure(rego: Rego, bundle: Bundle, result: TestResult) {
                    handlers.forEach { it.onFailure(rego, bundle, result) }
                }

                override fun onSuiteFinished(rego: Rego, bundle: Bundle, results: List<TestResult>) {
                    handlers.forEach { it.onSuiteFinished(rego, bundle, results) }
                }
            }
        }
    }
}
