package rego4k.testing

import rego4k.ast.sources.Location
import rego4k.errors.RegoException
import rego4k.evaluator.tracers.TraceEvent
import kotlin.time.Duration
import kotlin.time.toJavaDuration
import kotlin.time.toKotlinDuration

/**
 * The result of one test rule, as OPA's `tester.Result`.
 *
 * ```
 * TestResult(location = authz_test.rego:5, pkg = "data.authz_test", name = "test_allow", outcome = PASS, ...)
 * ```
 */
data class TestResult(
    /** The location of the test rule. */
    val location: Location?,
    /** The ref of the package of the test, for example `data.authz_test`. */
    val pkg: String,
    /**
     * The name of the test: the ref of the rule to its part with the prefix `test_` or `todo_test_`, for example
     * `test_allow` or `users.test_admin`. If a package has two rules with the same name, the second test is
     * `test_allow#01`, the third `test_allow#02`, and so on, as in OPA.
     */
    val name: String,
    val outcome: Outcome,
    /** The time of the compile of the query of the test and its evaluation. A skipped test has no time. */
    val duration: Duration,
    /** The error of an [Outcome.ERROR]. */
    val error: RegoException?,
    /** The output of `print` in the test, a line for each message. */
    val output: String,
    /** The trace of the test, if the runner is `traced`. Else it is empty. */
    val trace: List<TraceEvent>,
    /**
     * The test cases of a test rule with a ref head, for example `test_sums[tc.note] if { some tc in cases; ... }`.
     * Each test case passes if its value is `true`. See [TestCase].
     */
    val cases: List<TestCase>,
) {
    /** Creates a [TestResult] with a [java.time.Duration] [elapsed] time, for Java callers. */
    constructor(
        location: Location?,
        pkg: String,
        name: String,
        outcome: Outcome,
        elapsed: java.time.Duration,
        error: RegoException?,
        output: String,
        trace: List<TraceEvent>,
        cases: List<TestCase>,
    ) : this(location, pkg, name, outcome, elapsed.toKotlinDuration(), error, output, trace, cases)

    /** The elapsed time as a [java.time.Duration], for Java callers. */
    val elapsed: java.time.Duration get() = duration.toJavaDuration()

    /** The name of the package and the name of the test, for example `data.authz_test.test_allow`. */
    val fullName: String get() = "$pkg.$name"
}
