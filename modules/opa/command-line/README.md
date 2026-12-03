# rego4k-opa-command-line

`rego4k-opa-command-line` gives the `Opa` that runs the `opa` binary on the command line: `Opa.cli()`.

## Contents

- `Opa.cli(binary = "opa")`: the `Opa` that runs the binary at `binary`. The default `opa` finds the binary on the
  `PATH`. `CommandLineOpa` is the class of this `Opa`.

```kotlin
val shaken = bundle.shake(rego, "authz/allow", wasm = WasmModules.rebuiltBy(Opa.cli("/usr/local/bin/opa")))
```

`buildWasm` does these steps:
1. It makes a new temporary directory.
2. It writes the bundle to `in.tar.gz` in the directory.
3. It runs `opa build -b -t wasm -e <entrypoint>... -o out.tar.gz in.tar.gz` in the directory.
4. It reads `out.tar.gz`.
5. It deletes the directory.

If the binary does not start, or if `opa` fails, `buildWasm` throws an `OpaException`. The message holds the output of
`opa`, for example `error: entrypoint "authz/nothing" does not refer to a rule or policy decision`.

## The result is deterministic

With the same bundle and the same version of OPA, `buildWasm` gives the same bytes. `opa build -t wasm` writes the path
of each module into the wasm module, for example `authz/policy.rego`. The paths are the same for each call, because
`opa` runs in the temporary directory and reads `in.tar.gz`. If the paths held the name of the temporary directory,
each call would give other bytes. A test builds a bundle two times with OPA 1.23.0, and compares the bytes.

A change to the version of OPA can change the wasm module. Thus the hash of a shaken bundle with rebuilt wasm modules
depends on the version of OPA.

## Why it is a separate module

See the [README of `opa`](../README.md#why-the-modules-are-separate).

## Tests

`CommandLineOpaTest` runs the binary in `OPA_BIN` or in `.bench-tools/opa`. Without a binary, the tests that need it do
not run. The tests compare the decisions of rego4k with the decisions of `opa eval -b` on the shaken bundle. One test
removes the Rego from the shaken bundle, so that only the rebuilt wasm module can give the decision.

## Dependencies

- [`rego4k-opa-core`](../core/README.md) (`api`).
- No third-party libraries. The module starts the process with the JDK's `ProcessBuilder`.
