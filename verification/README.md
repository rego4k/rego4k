# verification

The modules that check the library in `modules`. They are not part of the library, and no application uses them.
Coding agents wrote most of the engine code, so these modules give the evidence that it is correct, with the OPA
binary as the oracle. See [Testing and verification](https://rego4k.dev/verification/).
- [`fuzz`](fuzz/README.md): the fuzzer. It examines properties of rego4k (targets) on generated cases: the comparison
  with native OPA, tree shaking and partial evaluation. `./gradlew fuzzGate` runs before each commit.
- [`benchmark`](benchmark/README.md): the benchmark against native OPA and OPA's WebAssembly build, and the thresholds
  that fail the build when rego4k gets much slower.
- [`mutation`](mutation/README.md): mutation testing with PIT, to find the gaps in the tests.
- [`capabilities`](capabilities/README.md): the contract tests of the capabilities of OPA, against each engine.
- [`soak`](soak/README.md): the long run of fuzzing and mutation testing on one machine (`./gradlew soak -Phours=48`),
  with a report of new differences and surviving mutants. It continues after a stop.
- [`reports`](reports/README.md): the reports of the long runs, with a table of their history. It is not a Gradle module.
- [`unused-code`](unused-code/README.md): the check that fails the build if a declaration has no use.
- [`opa-issues`](opa-issues/README.md): the triage of OPA's bug reports and security advisories, and the page of the
  reports that nobody has triaged yet. It is not a Gradle module.
- [`opa-latest`](opa-latest/README.md): the report of the checks against the latest release of OPA, the record of the
  tested versions and the documented differences. It is not a Gradle module.
