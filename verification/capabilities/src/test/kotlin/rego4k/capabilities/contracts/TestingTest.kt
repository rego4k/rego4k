package rego4k.capabilities.contracts

import org.junit.jupiter.api.TestFactory
import rego4k.capabilities.Case
import rego4k.capabilities.Engines
import rego4k.capabilities.Outcome.Errors
import rego4k.capabilities.Outcome.Result
import rego4k.capabilities.TestBundles.bundle
import rego4k.capabilities.contract
import rego4k.opa.capabilities.Testing
import rego4k.testing.TestCase
import rego4k.testing.TestResult

/**
 * The contract of [Testing]: `opa test -b . --format json`. Each result is
 * `file:row: <full name>: <outcome>`, with the code of its error, its output and its test cases. The time of a test
 * differs from run to run, so the cases do not compare it.
 */
class TestingTest {
    private fun results(testing: Testing, bundle: rego4k.bundles.Bundle) = testing.test(bundle).map(::text)

    private fun text(result: TestResult): String = listOfNotNull(
        "${result.location?.position}: ${result.fullName}: ${result.outcome}",
        result.error?.let { "${it.code}: ${it.message}" },
        result.output.takeIf { it.isNotEmpty() }?.let { "output: $it" },
        result.cases.takeIf { it.isNotEmpty() }?.let { "cases: " + it.joinToString(", ", transform = ::text) },
    ).joinToString(" | ")

    private fun text(case: TestCase): String = "${case.name} ${if (case.passed) "passed" else "failed"}" +
        if (case.cases.isEmpty()) "" else " (" + case.cases.joinToString(", ", transform = ::text) + ")"

    private val tests = bundle(
        "authz/policy.rego" to "package authz\n\nallow if input.user == \"alice\"\n",
        "authz/policy_test.rego" to """
            package authz_test

            import data.authz

            test_alice_is_allowed if authz.allow with input as {"user": "alice"}

            test_bob_is_allowed if authz.allow with input as {"user": "bob"}

            test_print if {
            	print("bob is", "denied")
            	authz.allow with input as {"user": "bob"}
            }

            todo_test_later if false

            test_division := 1 / 0

            test_conflict := x if {
            	some x in [1, 2]
            }
        """.trimIndent() + "\n",
        "a_test.rego" to "package a_test\n\ntest_first if true\n",
    )

    private val cases = listOf(
        Case<Testing>("passed, failed, skipped and errors, in the order of the files and the rows", Result(listOf(
            "a_test.rego:3: data.a_test.test_first: PASS",
            "authz/policy_test.rego:5: data.authz_test.test_alice_is_allowed: PASS",
            "authz/policy_test.rego:7: data.authz_test.test_bob_is_allowed: FAIL",
            "authz/policy_test.rego:9: data.authz_test.test_print: FAIL | output: bob is denied\n",
            "authz/policy_test.rego:14: data.authz_test.todo_test_later: SKIPPED",
            "authz/policy_test.rego:16: data.authz_test.test_division: FAIL",
            "authz/policy_test.rego:18: data.authz_test.test_conflict: ERROR | eval_conflict_error: rule data.authz_test.test_conflict produced conflicting values:\n  1 at authz/policy_test.rego:18\n  2 at authz/policy_test.rego:18",
        ))) { results(it, tests) },
        Case("a test with test cases", Result(listOf("sums_test.rego:3: data.sums_test.test_sums: FAIL | cases: one passed, two failed"))) {
            results(it, bundle("sums_test.rego" to """
                package sums_test

                test_sums[tc.note] if {
                	some tc in [{"note": "one", "a": 1, "sum": 2}, {"note": "two", "a": 1, "sum": 3}]
                	tc.a + 1 == tc.sum
                }
            """.trimIndent() + "\n"))
        },
        Case("a bundle with no tests", Result(emptyList<String>())) { results(it, bundle("a.rego" to "package a\n\nx := 1\n")) },
        Case<Testing>("a module that does not compile", Errors("a_test.rego:3: rego_unsafe_var_error: var y is unsafe")) {
            results(it, bundle("a_test.rego" to "package a_test\n\ntest_x if y\n"))
        },
    )

    @TestFactory
    fun `each engine runs the tests as OPA does`() = contract(Engines.testing, cases)
}
