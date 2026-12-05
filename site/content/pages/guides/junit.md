# Test your Rego with JUnit

Teams usually run their Rego tests with `opa test`. If the rest of your tests run in Gradle or Maven, that means a second
tool, and a second set of results to look at.

[`rego4k-testing-junit`](/docs/modules/#rego4k-testing-junit) turns each Rego test into a JUnit test instead. Gradle,
Maven and your IDE can then run them right next to your Kotlin tests, with the same outcomes as `opa test`.

The Kotlin on this page comes from one test class,
[`PolicyTests`](site/examples/src/test/kotlin/rego4k/examples/junit/PolicyTests.kt).

## Add the dependencies

```gradle junit-build-file
```

## Write the Rego tests

If you already have tests for `opa test`, you can skip to the next section.

Otherwise, put them next to your policies, in rules whose names start with `test_`. These are the tests for
`authz.rego`, the policy that all the guides use:

```rego guide-policy-tests
```

A test rule can also have **test cases** (`test_sums[tc.note] if { ... }`). JUnit shows it as a container, with a test for
each case. And if a test isn't ready yet, start its name with `todo_test_`, and JUnit will skip it.

## Run them with JUnit

Give `RegoTests.junit` the paths that you'd give to `opa test`, and return the result from a `@TestFactory`:

```kotlin junit-policies
```

You'll see a container for each package, with a test for each of its test rules. Each test knows the file and the line of
its rule, so your IDE can take you straight there.

When a test fails, its message is what `opa test -v` would print: the `print` output, the error, and the notes and failures
from the trace. If a module doesn't parse or compile, the factory throws the error.

If you want to test a **bundle**, along with its manifest, pass a `TestRunner` and the bundle. Set `traced = true` to see
the trace when a test fails:

```kotlin junit-bundle
```

## Fix the time of a test

Policies that read the time are awkward to test, because a test that passes today can fail tomorrow. This one only passes
during working hours:

```rego guide-hours
```

To get the same result every day, give the engine a **fixed clock**. You'll also need to add `Builtins.Provided.stdlib`,
because `time.now_ns` is a [provided builtin](/builtins/#a-query-result-can-be-reproduced):

```kotlin junit-clock
```

## Run them on the command line

Sometimes you just want to run the tests from a terminal. For that, use `rego4k test`, which is part of
[rego4k's command line](modules/cli/opa/README.md). It gives the same text and exit codes as `opa test`.

You can try it from a clone of the repository with [just](https://just.systems/), a command runner:

```sh
just test-rego -v ./policies
```

To check that the two match, we run 47 `opa test` commands with different flags, on 26 directories of policies, through
both `opa` and `rego4k`. Then we compare their output and exit codes.

`opa test` can still do some things that rego4k can't, like `--coverage` and `--bench`. The README of
[`rego4k-testing-core`](/docs/modules/#rego4k-testing-core) lists all the differences.
