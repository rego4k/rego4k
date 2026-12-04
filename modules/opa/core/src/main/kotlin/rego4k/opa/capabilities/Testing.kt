package rego4k.opa.capabilities

import rego4k.bundles.Bundle
import rego4k.testing.TestResult

/**
 * The tests of a policy, as `opa test -b . --format json` runs them: each rule whose name starts with `test_` is a test,
 * and each rule whose name starts with `todo_test_` is a skipped test. See the README of `rego4k-testing-core` for the
 * behaviour of `opa test`.
 */
interface Testing {
    /**
     * Runs the tests of the modules of [bundle], with the data of the bundle. Gives one [TestResult] for each test rule,
     * in the order of the files and then of the rows. OPA runs the tests in parallel, so the order of its output changes
     * from run to run. A result has no trace. If a module does not parse or compile, the function throws an
     * [rego4k.opa.OpaException].
     */
    fun test(bundle: Bundle): List<TestResult>
}
