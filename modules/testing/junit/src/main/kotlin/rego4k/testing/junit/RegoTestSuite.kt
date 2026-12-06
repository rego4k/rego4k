package rego4k.testing.junit

import rego4k.Rego
import rego4k.bundles.Bundle

/**
 * A suite of Rego tests that `RegoTestEngine` discovers and runs on JUnit Platform. Implement this interface in a
 * public top-level or static class with a no-arg constructor, or in a public Kotlin `object`:
 *
 * ```
 * class PolicySuite : RegoTestSuite {
 *     override val rego = Rego(Builtins.Pure.stdlib(Re2Engine))
 *     override val bundle = PolicyFiles.read(Path.of("policies"))
 * }
 * ```
 *
 * Unlike [RegoTests.junit] with `@TestFactory`, `RegoTestEngine` discovers the test rules before it evaluates them.
 * JUnit then reports the real duration of each Rego test, runs tests in parallel, and can run a single selected rule.
 */
interface RegoTestSuite {
    /** The engine that compiles the modules and evaluates the tests. */
    val rego: Rego

    /** The bundle of modules and data files to test (from `PolicyFiles.read` or `PolicyFiles.bundle`). */
    val bundle: Bundle

    /** If it is not null, the engine runs only the tests whose full names it finds, as `opa test --run`. */
    val filter: Regex? get() = null

    /** If true, an error of a builtin stops the test as `ERROR`, as `opa test --strict-builtin-errors`. */
    val strictBuiltinErrors: Boolean get() = false

    /** If true, each failed test shows its evaluation trace, as `opa test -v`. */
    val traced: Boolean get() = true

    /** The maximum number of tests that run at the same time (at least 1). The default is the number of processors. */
    val parallel: Int get() = Runtime.getRuntime().availableProcessors()

    /** Called when a test rule fails or errors. By default, uses handlers discovered through `ServiceLoader`. */
    val failureHandler: RegoTestFailureHandler get() = RegoTestFailureHandler.discovered()
}
