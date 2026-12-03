# rego4k-opa-core

`rego4k-opa-core` declares `Opa`: the operations that rego4k asks of OPA. rego4k does not do these operations itself.

## Contents

- `Opa`: an interface with one operation, `buildWasm(bundle, entrypoints)`. It compiles the Rego of a bundle to
  WebAssembly, as `opa build -b -t wasm -e <entrypoint>...` does, and gives the bundle that OPA builds.
- `WasmModules.rebuiltBy(opa)`: the option of `Bundle.shake` that gives the shaken bundle new wasm modules, built by
  `opa` from the shaken Rego. See "Wasm modules" in the [README of `rego4k-bundles-core`](../../bundles/core/README.md#wasm-modules).
- `OpaException`: OPA failed, or rego4k could not start it.

```kotlin
val shaken = bundle.shake(rego, "authz/allow", wasm = WasmModules.rebuiltBy(Opa.cli()))
```

`Opa.cli()` is in [`rego4k-opa-command-line`](../command-line/README.md). An application can give its own `Opa`, for
example a fake `Opa` in a test.

## Why it is a separate module

See the [README of `opa`](../README.md#why-the-modules-are-separate).

## Dependencies

- [`rego4k-bundles-core`](../../bundles/core/README.md) (`api`).
- No third-party libraries.
