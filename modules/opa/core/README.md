# rego4k-opa-core

`rego4k-opa-core` declares the capabilities of OPA as interfaces, and the sets of capabilities `Toolchain` and `Opa`.
It has no engine. See the [README of `opa`](../README.md) for the capabilities, the engines and an example.

## Contents

- `rego4k.opa.capabilities`: one interface for each capability of OPA, with its requests and its responses.
  - `Evaluation`: `query` (`opa eval`, `POST /v1/query`) and `data` (`POST /v1/data/{path}`), with `EvalOptions`,
    `QueryResponse` and `DataResponse`.
  - `Checking`: `check` (`opa check`). It gives the errors of Rego.
  - `Formatting`: `format` (`opa fmt`).
  - `Parsing`: `parse` (`opa parse --format json`). It gives OPA's AST JSON.
  - `BundleBuilding`: `build` (`opa build -b`). It gives a Rego bundle.
  - `WasmBuilding`: `buildWasm` (`opa build -b -t wasm -e <entrypoint>...`). It gives the bundle that OPA builds, with
    the wasm modules.
  - `PartialEvaluation`: `partial` (`opa eval --partial`, `POST /v1/compile`), with `PartialResponse`.
  - `Testing`: `test` (`opa test --format json`). It gives the `TestResult`s of
    [`rego4k-testing-core`](../../testing/core/README.md).
- `Toolchain`: the capabilities that rego4k shares with OPA. `Opa`: all the capabilities of the `opa` binary.
- `OpaException`: the errors of Rego that an engine gave, as `RegoException`s, or the reason why the engine could not
  run. `OpaException.regoErrors` reads the errors in OPA's JSON, and `OpaException.location` reads a location.
- `WasmModules.rebuiltBy(wasm)`: the option of `Bundle.shake` that gives the shaken bundle new wasm modules, built by
  a `WasmBuilding` from the shaken Rego. See "Wasm modules" in the [README of `rego4k-bundles-core`](../../bundles/core/README.md#wasm-modules).

```kotlin
val shaken = bundle.shake(rego, "authz/allow", wasm = WasmModules.rebuiltBy(Opa.cli()))
```

`Opa.cli()` is in [`rego4k-opa-command-line`](../command-line/README.md). An application can give its own engine, for
example a fake `WasmBuilding` in a test.

## Why it is a separate module

See the [README of `opa`](../README.md#why-the-modules-are-separate).

## Dependencies

- [`rego4k-bundles-core`](../../bundles/core/README.md) (`api`).
- [`rego4k-testing-core`](../../testing/core/README.md) (`api`), for the results of `Testing`. It has no other
  dependencies.
- No third-party libraries.
