# mutation

Mutation testing of `rego4k-core` and `rego4k-builtins-stdlib-pure` with [PIT](https://pitest.org). PIT makes small
changes (mutants) to the bytecode, and runs the tests against each mutant. A mutant that no test finds shows a gap in
the tests.

This module holds `FuzzGateTest`, the fuzz gate as a JUnit test, so that PIT runs the gate against each mutant that the
faster tests do not find. It is a separate module because the gate needs the OPA binary, and `./gradlew check` must not
need it. `./gradlew pitest` is not part of `check`, because it takes hours. See [Mutation testing](https://rego4k.dev/verification/#mutation-testing)
for the options and the first scores.
