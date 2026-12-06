# rego4k-testing-debugger

`rego4k-testing-debugger` opens the time-travelling debugger in a browser when Rego tests fail in JUnit, gated by an
environment variable.

## Usage

Add `rego4k-testing-debugger` to your test dependencies. `rego4k-testing-junit` discovers `RegoTestDebugger` through
`ServiceLoader`, so both `RegoTestEngine` (`RegoTestSuite`) and `RegoTests.junit` (`@TestFactory`) use it with no extra
code.

Run tests normally to keep the debugger off. Set `REGO4K_DEBUG` to debug failures:

```sh
REGO4K_DEBUG=true ./gradlew test --tests "PolicySuite"
REGO4K_DEBUG=each ./gradlew test --tests "PolicySuite"
REGO4K_DEBUG=test_admin ./gradlew test
```

The value of the environment variable controls both the mode and which failed tests open the debugger:
- Unset, empty, `false` or `0`: disabled.
- `true`, `1`, `suite` or `all`: wait for the full test suite to finish, then open one debugger session with all failed
  rules and the suite counts (`failed`, `passed` and `skipped`).
- `each` or `first`: pause on each failing test rule as it fails. The top bar shows **Run rest of suite** to stop
  pausing and open all failed rules together when the suite finishes.
- `each:<regex>` or `suite:<regex>`: set the mode and match only failed rules whose full name (`data.<pkg>.<test>`)
  matches `<regex>`.
- Any other value: a regex matched against the test's full name, waiting for the full test suite to finish.

Each failed rule opens paused at the failing step (`Fail` or `Error`) so you see the local variables, the read input
and data, and the full call stack at once. Use **Step back** to travel backwards, **Step 1** to jump to the start of
the rule, or **Edit** and **Test** to test a fix against the full suite in the browser. Click **Continue test run** to
resume JUnit.

### Custom environment variable or default mode

Pass your own `RegoTestDebugger` to `RegoTestSuite.failureHandler` or `RegoTests.junit(..., onFailure = ...)`:

```kotlin
class PolicySuite : RegoTestSuite {
    override val rego = Rego.standard(Re2Engine)
    override val bundle = PolicyFiles.read(Path.of("policies"))
    override val failureHandler = RegoTestDebugger(envVar = "MY_REGO_DEBUG", defaultMode = DebugMode.EACH_FAILURE)
}
```

## Why it is a separate module

`rego4k-testing-debugger` brings in `rego4k-server-debugger` and its HTTP server. Applications that only want JUnit test
execution (`rego4k-testing-junit`) do not pull in the debugger unless they add this module.

## Dependencies

- [`rego4k-testing-junit`](../junit/README.md) (`api`).
- [`rego4k-server-debugger`](../../server/debugger/README.md) (`api`).
