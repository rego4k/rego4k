# Tests of Rego

A Rego test is a rule whose name starts with `test_`, and most people run them with `opa test`. rego4k can run them too,
so you don't need the `opa` binary.

[`rego4k-testing-core`](/docs/modules/#rego4k-testing-core) gives you the **outcomes** and the **text** of `opa test` of
[OPA](https://www.openpolicyagent.org) 1.23.0. [`rego4k-testing-junit`](/docs/modules/#rego4k-testing-junit) turns each
Rego test into a **JUnit test**.

## Run the tests

`PolicyFiles.read` reads the files that `opa test <path>...` would read. Each `.rego` file is a **module**, and each
`.json` or `.yaml` file is **data** at the path of its directory.

`TestRunner` runs the tests, and `PrettyReport` gives you the text of `opa test` or `opa test -v`:

```kotlin docs-testing-runner
```

If you'd rather make your own report, there's a `TestResult` for each test rule. It has the **outcome** (`PASS`, `FAIL`,
`SKIPPED` or `ERROR`), the **duration**, the **error**, the `print` **output** and the **test cases**.

`TestRunner` runs the tests **in parallel** across your available processors, while keeping the results in the order of
your files and rules. If you want to limit concurrency, or run tests one after the other on the calling thread, pass
`parallel = 4` or `parallel = 1` (or `-p` on the command line).

Your tests can only call the builtins of your **engine**. If a rule has **test cases** (`test_sums[tc.note] if { ...
}`), it needs `internal.test_case`, which is in `Builtins.Pure.stdlib(regex)`.

We copy the rules of `opa test` closely, but there are some **differences**. For example, rego4k doesn't have the flags
`--coverage` and `--bench`. The README of
[`rego4k-testing-core`](modules/testing/core/README.md#the-behaviour-of-opa-test) lists them all.

You might also want to run the same tests with OPA itself. With the capability **`Testing`** of
[`rego4k-opa-core`](/docs/modules/#rego4k-opa-core), `Opa.cli()` runs `opa test --format json`,
`Toolchain.embedded(rego)` runs `TestRunner`, and both give you the same `TestResult`s (see [OPA as an
engine](/docs/opa/)).

## In JUnit

If the rest of your tests are in JUnit, your Rego tests can be too. `RegoTests.junit` returns them as **JUnit 5 dynamic
tests** for a `@TestFactory`, with a container for each **package**.

Your IDE can jump from a test to its rule, and a **failure** shows the text of `opa test -v`. [Test your Rego with
JUnit](/guides/junit/) shows you how to set it up.

## `http.send` in a test

A policy that calls `http.send` needs a server to talk to, which is a nuisance in a test. So give the engine
`Builtins.httpSend` with an [http4k](https://www.http4k.org) **handler in memory** instead. It gets each request of the
policy, and nothing goes over the network:

```kotlin docs-testing-http-send
```

Your policy won't notice the difference, because it gets the **results of OPA**: the same request object, the same
response object and the same errors. See [`rego4k-builtins-http4k-send`](/docs/modules/#rego4k-builtins-http4k-send).
