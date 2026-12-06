# Testing

[opa test](https://www.openpolicyagent.org/docs/policy-testing) is the native testing tool for Rego.

You give it a file path, and it discovers Rego sources/bundles and evaluates all the rules it can find whose names
start with `test_`.

These rego4k modules run the same test suites with rego4k, without the `opa` binary, and give the same outcomes
and the same text as `opa test` in OPA 1.23.0.

We then add JUnit integration and an improved developer experience when tests fail, to save you time in
understanding why the test failed.

## Launch a rich debugger to quickly understand policy behaviour

We combine these modules with `rego4k-server-debugger` to automatically launch the
`rego4k-testing-debugger` when tests fail. This is a time-travelling debugger
that allows you to step forwards and backwards through policy execution, seeing
exactly how your policy reached the decision it did.

![The time-travelling debugger paused on a failed Rego test, with the Continue test run bar at the top.](https://rego4k.dev/images/test-debugger-light.png)

## JUnit adapters

We offer adapters to JUnit so you can run `opa test` suites with integration to
build tools like gradle, or just a more comfortable experience in your IDE on a
project that is mostly JVM code.

As with everything else in rego4k, you are free to use [`core`](core/README.md) to build your own `opa test` related
tools.

| Module                           | Artifact                  | For                                                                                                                                                                                                    |
|----------------------------------|---------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| [`core`](core/README.md)         | `rego4k-testing-core`     | `TestRunner`: it finds the test rules, runs them and gives a `TestResult` for each. `PrettyReport` gives the text of `opa test` and `opa test -v`. `PolicyFiles` reads the files of `opa test <path>`. |
| [`junit`](junit/README.md)       | `rego4k-testing-junit`    | `RegoTestEngine` (a JUnit Platform `TestEngine` for `RegoTestSuite` classes) and `RegoTests.junit` (JUnit 5 dynamic tests), so that Gradle and an IDE can work with `opa test` suites.                 |
| [`debugger`](debugger/README.md) | `rego4k-testing-debugger` | `RegoTestDebugger`: opens the time-travelling debugger on a failed Rego test in JUnit, gated by an environment variable (`REGO4K_DEBUG` by default).                                                   |

## Why the modules are separate

- `rego4k-testing-core` has no test framework and no builtins. Your application just needs to provide a configured
  instance of `Rego`. It is not coupled to JUnit.
- `rego4k-testing-junit` adds adapters for the JUnit API, and pulls in JUnit as a dependency
- `rego4k-testing-debugger` requires `rego4k-server-debugger` as a dependency

The command `rego4k test` of [`rego4k-cli-opa`](../cli/opa/README.md) uses this module to run the tests on the command
line, with the flags, the text and the exit codes of `opa test`, and OPA's builtins. `just test-rego <path>` runs it.
