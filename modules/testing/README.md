# testing

The Rego tests of policies, as `opa test` runs them. A team writes tests in Rego: rules whose names start with
`test_`. These modules run the tests with rego4k, without the `opa` binary, and give the same outcomes and the same text
as `opa test` of OPA 1.23.0.

| Module | Artifact | For |
|---|---|---|
| [`core`](core/README.md) | `rego4k-testing-core` | `TestRunner`: it finds the test rules, runs them and gives a `TestResult` for each. `PrettyReport` gives the text of `opa test` and `opa test -v`. `PolicyFiles` reads the files of `opa test <path>`. |
| [`junit`](junit/README.md) | `rego4k-testing-junit` | `RegoTestEngine` (a JUnit Platform `TestEngine` for `RegoTestSuite` classes) and `RegoTests.junit` (JUnit 5 dynamic tests), so that Gradle and an IDE show each Rego test. |
| [`debugger`](debugger/README.md) | `rego4k-testing-debugger` | `RegoTestDebugger`: opens the time-travelling debugger on a failed Rego test in JUnit, gated by an environment variable (`REGO4K_DEBUG` by default). |

## Why the modules are separate

- `rego4k-testing-core` has no test framework and no builtins. The application gives the `Rego`, with the builtins that
  its policies call. Thus the runner can run in a build tool, in a server or in a test.
- `rego4k-testing-junit` brings the JUnit API as a dependency. An application that does not use JUnit does not get it.
- `rego4k-testing-debugger` brings `rego4k-server-debugger` as a dependency. An application that only runs JUnit tests does not get the debugger server unless it adds this module.

The command `rego4k test` of [`rego4k-cli-opa`](../cli/opa/README.md) runs the tests on the command line, with the flags, the
text and the exit codes of `opa test`, and OPA's builtins. `just test-rego <path>` runs it. It is in `rego4k-cli-opa`,
because a command line cannot know the builtins that a policy needs, so it depends on all the builtins of OPA. A
library does not need that.

`rego4k-testing-core` depends on [`rego4k-bundles-core`](../bundles/core/README.md), because the tests of a bundle need
its modules and its data files, and `opa test --bundle` reads a bundle.
