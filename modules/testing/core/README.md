# rego4k-testing-core

`rego4k-testing-core` runs the Rego tests of policies, as `opa test` does. It gives the outcome of each test, and the
text of `opa test`.

## Contents

- `TestRunner(rego, filter, strictBuiltinErrors, traced, parallel)`: the runner. `run(modules, data)` and `run(bundle)`
  give a `TestResult` for each test rule. `RegoTestRunner` is the default implementation. By default, `parallel` is the
  number of processors; with `parallel = 1`, the tests run one after the other on the current thread.
- `TestResult`: the package, the name and the location of a test, its `Outcome` (`PASS`, `FAIL`, `SKIPPED` or `ERROR`),
  its duration, its error, its `print` output, its trace (if the runner is `traced`) and its test cases (`TestCase`).
- `PolicyFiles.read(path...)` reads the files of `opa test <path>...`. `PolicyFiles.bundle(path)` reads the bundle of
  `opa test --bundle <path>`.
- `PrettyReport.text(results, verbose)`: the text of `opa test`, or of `opa test -v` if `verbose` is true.
- `rules`: `TestRules` finds the test rules of parsed modules, and does the two rewrites of OPA's runner.

```kotlin
val rego = Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.Provided.stdlib)
val results = TestRunner(rego).run(PolicyFiles.read(Path.of("policies")))
print(PrettyReport.text(results))
if (results.any { it.outcome != Outcome.PASS }) exitProcess(2)
```

The `Rego` gives the builtins. The tests need the builtins that the policies call, and `internal.test_case` for a test
with test cases. `Builtins.Pure.stdlib(regex)` has `internal.test_case`.

## The behaviour of `opa test`

We examined `opa test` of OPA 1.23.0 with the binary and with its source (`v1/tester`). The runner copies this behaviour:
- A test is a rule whose ref has a part with the prefix `test_` before its first var, in any package. The name of the
  test is the ref to that part, for example `test_allow` or `users.test_admin`.
- A rule with the prefix `todo_test_` is a skipped test. The runner does not evaluate it. A rule with the prefix `todo_`
  only is not a test.
- The query of a test is the document of the rule, for example `data.authz_test.test_allow`. The test has no input.
  The test passes if the value is `true`. It fails if the value is undefined, or another value, `false` and `7` too.
- If the query gives an error, the outcome is `ERROR`. Examples are a conflict, and a function with the prefix `test_`:
  OPA evaluates it as a ref, and the type checker gives "function ... used as reference, not called". OPA 1.23.0 does
  not call a test function with arguments.
- An error of a builtin makes the call undefined, so the test fails. With `--strict-builtin-errors`, the error stops the
  test, and the outcome is `ERROR`.
- If a package has two rules with the name of a test, the second test has the name `test_x#01`, the third `test_x#02`,
  and so on. A default rule counts. Each rule of a test is a separate test.
- A rule with a var in its ref head has test cases (OPA 1.x): `test_sums[tc.note] if { some tc in cases; ... }`. Each
  key of its value is a test case, and passes if its value is `true`. OPA injects a call of `internal.test_case` after
  the first expression where each var of the head occurs, so that a test case whose body fails after the call fails.
  A test case with test cases below it is an object. The summary counts each test case as one test.
- `--run <regex>` runs the tests whose full names the regex finds, for example `data.authz_test.test_allow`.
- `print` writes to the output of the test. The text shows the output of a test that did not pass, and with `-v` of each
  test. An undefined argument is `<undefined>`.
- The exit code is 0 if each test passed, 2 if a test failed, gave an error or was skipped (0 for a skipped test with
  `-z`), and 1 if a file did not load or a module did not compile. With `--fail-on-empty`, no tests is exit code 1.
- The default text shows each test that did not pass: its location, its name, its outcome, its time, its output and its
  error. Then a line, and the number of tests of each outcome: `PASS: 4/5`.
- With `-v`, the text shows each test, then `FAILURES`, with the trace of each failed test: the notes of `trace` and
  the failures, after the steps of the queries that hold them. OPA's writer of indented text indents at the start of
  each write. Thus each line of a trace has two spaces after its location column and two spaces at its end.

## Differences from `opa test`

- OPA runs the tests in parallel, and its output order changes from run to run. rego4k also runs the tests in parallel,
  and keeps the results in the order of the names of the files and then of the rules.
- OPA prints a `Traceback:` after an error: the stack of the queries at the error. rego4k does not record the stack.
- OPA 1.23.0 lists the conflicting values of a conflict in its message. The conflict errors of rego4k do not list them.
- OPA stops a test after 5 s (`--timeout`). rego4k has no time limit.
- OPA finds the modules in the order of a Go map, so the new name of a second test in another file can change from run
  to run. rego4k gives the new names in the order of the files.
- These flags of `opa test` are not supported: `--coverage` and `--threshold`, `--bench`, `--format json` and `gobench`,
  `--explain` (the runner keeps the whole trace, and `-v` shows the notes and the failures), `--var-values`, `--watch`,
  `--count`, `--timeout`, `--target wasm`, `--ignore`, `--schema`, `--capabilities` and `--v0-compatible`.
- `--bundle` reads one bundle.

## Tests

`TestRunnerTest` runs a bundle. `ComparisonWithOpaTest` in [`rego4k-cli-opa`](../../cli/opa/README.md) compares the text and
the exit codes of `rego4k test` with `opa test` on 26 directories of policies.

## Dependencies

- [`rego4k-bundles-core`](../../bundles/core/README.md) (`api`), and with it `rego4k-core`.
- No third-party libraries.
