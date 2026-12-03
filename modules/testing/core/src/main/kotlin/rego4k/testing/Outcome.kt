package rego4k.testing

/** The outcome of a test, as `opa test` shows it. */
enum class Outcome {
    /** The value of the test rule is `true`. For a rule with test cases, each test case passes. */
    PASS,

    /** The test rule is undefined, or its value is not `true`, or a test case fails. */
    FAIL,

    /** The name of the rule starts with `todo_test_`. The runner does not evaluate it. */
    SKIPPED,

    /** The query of the test gave an error, for example a conflict, or a type error of the query. */
    ERROR,
}
