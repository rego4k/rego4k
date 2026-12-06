# rego4k-testing-debugger

`rego4k-testing-debugger` opens the time-travelling debugger in a browser when a Rego test fails in JUnit, gated by an
environment variable.

## Usage

Add `rego4k-testing-debugger` to your test dependencies. `rego4k-testing-junit` discovers `RegoTestDebugger` through
`ServiceLoader`, so both `RegoTestEngine` (`RegoTestSuite`) and `RegoTests.junit` (`@TestFactory`) use it with no extra
code.

Run tests normally to keep the debugger off. Set `REGO4K_DEBUG` to debug failures:

```sh
REGO4K_DEBUG=true ./gradlew test --tests "PolicySuite"
REGO4K_DEBUG=test_admin ./gradlew test
```

The value of the environment variable controls which failed tests open the debugger:
- Unset, empty, `false` or `0`: disabled.
- `true` or `1`: open the debugger for every failed test.
- Any other value: a regex matched against the test's full name (`data.<pkg>.<test>`).

When a matching test fails, the debugger starts on a free localhost port, opens paused at the start of the failing test,
and waits until you click **Continue test run** in the top bar (or stop the test run).

### Custom environment variable

Pass your own `RegoTestDebugger` to `RegoTestSuite.failureHandler` or `RegoTests.junit(..., onFailure = ...)`:

```kotlin
class PolicySuite : RegoTestSuite {
    override val rego = Rego.standard(Re2Engine)
    override val bundle = PolicyFiles.read(Path.of("policies"))
    override val failureHandler = RegoTestDebugger(envVar = "MY_REGO_DEBUG")
}
```

## Why it is a separate module

`rego4k-testing-debugger` brings in `rego4k-server-debugger` and its HTTP server. Applications that only want JUnit test
execution (`rego4k-testing-junit`) do not pull in the debugger unless they add this module.

## Dependencies

- [`rego4k-testing-junit`](../junit/README.md) (`api`).
- [`rego4k-server-debugger`](../../server/debugger/README.md) (`api`).
