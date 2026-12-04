# Tests of Rego

A Rego test is a rule whose name starts with `test_`. `opa test` runs the tests of a directory.

In rego4k, [`rego4k-testing-core`](/docs/modules/#rego4k-testing-core) runs them with the **outcomes** and the **text** of `opa test` of [OPA](https://www.openpolicyagent.org) 1.23.0.
[`rego4k-testing-junit`](/docs/modules/#rego4k-testing-junit) makes each Rego test a **JUnit test**.

## Run the tests

`PolicyFiles.read` reads the files of `opa test <path>...`:

- each `.rego` file is a **module**;
- each `.json` or `.yaml` file is **data** at the path of its directory.

`TestRunner` runs the tests, and gives a `TestResult` for each test rule: its **outcome** (`PASS`, `FAIL`, `SKIPPED`
or `ERROR`), its **duration**, its **error**, its `print` **output** and its **test cases**.

`PrettyReport` gives the text of `opa test`, or of `opa test -v`.

```kotlin docs-testing-runner
```

The **engine** gives the builtins of the tests. A test rule with **test cases** (`test_sums[tc.note] if { ... }`) needs
`internal.test_case`, and `Builtins.Pure.stdlib(regex)` has it.

The README of [`rego4k-testing-core`](modules/testing/core/README.md#the-behaviour-of-opa-test) tells each **rule** of
`opa test` that the runner copies, and the **differences**. For example, rego4k does not have the flags `--coverage`
and `--bench`.

The capability **`Testing`** of [`rego4k-opa-core`](/docs/modules/#rego4k-opa-core) runs the tests of a bundle with
OPA or with rego4k (see [OPA as an engine](/docs/opa/)). `Opa.cli()` runs `opa test --format json`, and
`Toolchain.embedded(rego)` runs `TestRunner`. Both give the same `TestResult`s.

## In JUnit

`RegoTests.junit` gives the tests as **JUnit 5 dynamic tests** for a `@TestFactory`. Each **package** is a container.

- The **source** of each test is the file and the line of its rule, so an IDE goes to the rule from the test.
- A **failure** shows the text of `opa test -v` for the test.

See [Test your Rego with JUnit](/guides/junit/).

## `http.send` in a test

A policy that calls `http.send` needs the **network** in production. In a test, give the engine `Builtins.httpSend`
with an [http4k](https://www.http4k.org) **handler in memory**. The handler gets each request of the policy, and the
test needs no network or server:

```kotlin docs-testing-http-send
```

The builtin gives the **results of OPA**: the same request object, the same response object, and the same errors. See
[`rego4k-builtins-http4k-send`](/docs/modules/#rego4k-builtins-http4k-send).
