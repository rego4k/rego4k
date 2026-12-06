# rego4k-testing-junit

`rego4k-testing-junit` runs the Rego tests of policies on JUnit Platform. Gradle, Maven and an IDE then show each Rego
test with the tests of the application. It offers two ways to run them:

- `RegoTestEngine` (package `rego4k.testing.junit.engine`): a JUnit Platform `TestEngine` that JUnit discovers through
  `ServiceLoader`. It discovers the test rules of each `RegoTestSuite` before it evaluates them, runs them in parallel,
  reports each test's real duration, and supports single-rule selection.
- `RegoTests.junit`: JUnit 5 dynamic tests for a `@TestFactory`.

## Which one to use

Use `RegoTestEngine` (`RegoTestSuite`) for standalone Rego suites when you want:
- Real per-test durations in Gradle, Maven and your IDE.
- Single-rule selection, so re-running one failed test evaluates only that rule.
- Minimal boilerplate with no `@TestFactory` method.

Use `RegoTests.junit` (`@TestFactory`) when you need:
- JUnit Jupiter annotations or extensions, such as `@TempDir`, `@Tag`, `@Disabled`, `@BeforeAll`, `@ExtendWith`, Spring
  Boot test contexts or Testcontainers.
- More than one bundle or engine setup inside a single test class, for example wrapping several bundles in
  `dynamicContainer`.
- A custom `TestRunner` implementation instead of `RegoTestRunner`.
- IDE gutter run buttons on individual methods out of the box.

## Contents

### JUnit Platform `TestEngine`

Implement `RegoTestSuite` in a top-level or static class with a no-arg constructor, or in a Kotlin `object`:

```kotlin
class PolicySuite : RegoTestSuite {
    override val rego = Rego.standard(Re2Engine)
    override val bundle = PolicyFiles.read(Path.of("policies"))
}
```

JUnit Platform discovers `RegoTestEngine` (ID `rego4k`) automatically when `rego4k-testing-junit` is on the test
classpath. If no `RegoTestSuite` exists, the engine discovers zero tests and does nothing.

- Each suite, package and test rule is a JUnit descriptor, with the file and line of each rule (`FileSource`).
- During execution, the engine compiles each suite one time and runs its rules in parallel (up to `parallel` threads).
- Dynamic test cases (`test_sums[tc.note]`) register as child tests during execution.
- A failure or error fails the test with the text of `opa test -v`. A `todo_test_` rule is skipped.

### JUnit 5 `@TestFactory`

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
- `org.junit.platform:junit-platform-engine` (`api`).
