# Test your Rego with JUnit

[`rego4k-testing-junit`](/docs/modules/#rego4k-testing-junit) makes each Rego test a JUnit test, so Gradle, Maven and the IDE run it and show it next to the
Kotlin tests. The outcomes are the outcomes of `opa test`.

Teams write **Rego tests** for their policies: rules whose names start with `test_`. **`opa test`** runs them, apart
from the build of the application.

Each block of Kotlin on this page is a part of the complete test class
[`PolicyTests`](site/examples/src/test/kotlin/rego4k/examples/junit/PolicyTests.kt) in `site/examples`.

## Add the dependencies

```gradle junit-build-file
```

## Write the Rego tests

Put the tests **next to the policies**, as for `opa test`. These are the tests of the policy `authz.rego` of the
guides:

```rego guide-policy-tests
```

- A test rule with **test cases** (`test_sums[tc.note] if { ... }`) is a container in JUnit, with a test for each
  case.
- A rule whose name starts with **`todo_test_`** is a skipped test.

## Run them with JUnit

**`RegoTests.junit`** runs the tests of the files at the paths, as `opa test <path>` does, and gives JUnit 5 dynamic
tests to a `@TestFactory`:

```kotlin junit-policies
```

- Each **package** is a container, with a dynamic test for each test rule.
- A **failure** or an **error** fails its dynamic test. The message is the text of `opa test -v` for the test: the
  `print` output, the error, and the notes and the failures of the trace.
- The **source** of each test is the file and the line of the rule, so the IDE goes to the rule from the test.
- If a module does not **parse or compile**, the factory throws the error.

To run the tests of a **bundle**, with its manifest, give a `TestRunner` and the bundle. With **`traced = true`**, a
failure shows the trace:

```kotlin junit-bundle
```

## Fix the time of a test

A policy that reads the time gives a different result on another day. Give the engine a **fixed clock**, so that the
test gives the same result on each day.

`time.now_ns` is a **provided builtin**, so add `Builtins.Provided.stdlib`.

```rego guide-hours
```

```kotlin junit-clock
```

See [A query result can be reproduced](/builtins/#a-query-result-can-be-reproduced).

## Run them on the command line

**`rego4k test`**, the `test` command of [rego4k's command line](modules/cli/opa/README.md), runs the tests as
`opa test` does, with the text and the exit codes of `opa test`.

From the repository, with [just](https://just.systems/), a command runner:

```sh
just test-rego -v ./policies
```

A test of rego4k runs **45 `opa test` commands**, with different flags, on 26 directories of policies, through both
`opa` and `rego4k`. It compares their output and exit codes.

The README of [`rego4k-testing-core`](/docs/modules/#rego4k-testing-core) lists the
**differences** from `opa test`, for example the flags `--coverage` and `--bench`, which rego4k does not have.
