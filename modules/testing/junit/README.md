# rego4k-testing-junit

`rego4k-testing-junit` gives the Rego tests of policies to JUnit 5 as dynamic tests. Gradle, Maven and an IDE then show
each Rego test with the tests of the application.

## Contents

`RegoTests.junit(rego, File("policies"))` runs the tests of the files at the paths, as `opa test policies` does, and
gives the dynamic nodes for a `@TestFactory`:

```kotlin
class PolicyTest {
    @TestFactory
    fun policies() = RegoTests.junit(Rego.standard(Re2Engine), File("policies"))
}
```

- Each package is a container, with a dynamic test for each test rule.
- A test rule with test cases (`test_sums[tc.note] if { ... }`) is a container, with a dynamic test for each test case.
- A failure or an error fails its dynamic test. The message is the text of `opa test -v` for the test: the `print`
  output, the error, and the notes and the failures of the trace.
- A skipped test (`todo_test_`) aborts its dynamic test, so JUnit shows it as skipped.
- The source of each node is the file and the line of the rule (`file:/.../authz_test.rego?line=12`). An IDE goes to
  the rule from the test.

`RegoTests.junit(runner, bundle)` takes a `TestRunner` and a bundle, for example a bundle with its manifest:

```kotlin
@TestFactory
fun bundle() = RegoTests.junit(TestRunner(rego, traced = true), PolicyFiles.bundle(Path.of("bundles/http-api")))
```

The runner runs all the tests when JUnit calls the factory. Thus each dynamic test shows the outcome, not the time of
its Rego test. If a module does not parse or compile, the factory throws the error.

## Use in rego4k

The demo of the server ([`demo`](../../../demo/README.md)) has tests in its bundles `default`, `expenses`,
`orders` and `platform`. `DemoBundlesTest` runs them with this module.

## Why it is a separate module

See the [README of `testing`](../README.md#why-the-modules-are-separate).

## Dependencies

- [`rego4k-testing-core`](../core/README.md) (`api`).
- `org.junit.jupiter:junit-jupiter-api` (`api`).
