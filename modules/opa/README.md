# opa

OPA itself, as a part of a rego4k system. rego4k cannot do some operations of OPA, for example compile Rego to
WebAssembly. An application that needs such an operation gives rego4k an `Opa`. The modules of this directory hold
these parts:

| Module | Artifact | For |
|---|---|---|
| [`core`](core/README.md) | `rego4k-opa-core` | The `Opa` interface: the operations that rego4k asks of OPA. It also has the option of `Bundle.shake` that builds new wasm modules with an `Opa`. |
| [`command-line`](command-line/README.md) | `rego4k-opa-command-line` | `Opa.cli()`: the `Opa` that runs the `opa` binary with the JDK's `ProcessBuilder`. |

## Why the modules are separate

The interface and its implementation are in different modules, so that an application can give its own `Opa`, and
not get the code that starts a process. For example, a test can give a fake `Opa`. A module that starts a process is
also a part of the attack surface that a review must examine. Only an application that adds `rego4k-opa-command-line`
gets that code.

`Opa` depends on [`rego4k-bundles-core`](../bundles/core/README.md), because its operation takes a bundle and gives a
bundle. Thus `rego4k-bundles-core` cannot depend on `Opa`. `Bundle.shake` takes a `WasmModules` option, and
`rego4k-opa-core` gives the option that uses an `Opa`: `WasmModules.rebuiltBy(opa)`.

`Opa` has no default implementation in `rego4k-opa-core`, because `rego4k-opa-core` does not depend on
`rego4k-opa-command-line`. Thus `rego4k-opa-command-line` adds `Opa.cli()` to the companion of `Opa`.
