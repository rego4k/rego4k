# rego4k-opa-command-line

`rego4k-opa-command-line` gives the `Opa` that runs the `opa` binary on the command line: `Opa.cli()`. It has all
the capabilities of [`rego4k-opa-core`](../core/README.md).

## Contents

- `Opa.cli(binary = "opa")`: the `Opa` that runs the binary at `binary`. The default `opa` finds the binary on the
  `PATH`. `CommandLineOpa` is the class of this `Opa`.

```kotlin
val opa = Opa.cli("/usr/local/bin/opa")
val allowed = opa.data(bundle, "authz/allow", input).result
val shaken = bundle.shake(rego, "authz/allow", wasm = WasmModules.rebuiltBy(opa))
```

Each call does these steps:
1. It makes a new temporary directory, with the files of the bundle in its directory `bundle`.
2. It runs one `opa` command in the directory `bundle`, with `-b .`. The input is `../input.json`, and the query comes
   from stdin.
3. It reads the output of `opa`.
4. It deletes the directory.

| Capability | Command |
|---|---|
| `Evaluation.query` | `opa eval -b . --format json` with the query |
| `Evaluation.data` | `opa eval -b . --format json` with the query `data["authz"]["allow"]` for the path `authz/allow` |
| `Checking.check` | `opa check -b . --format json` |
| `Formatting.format` | `opa fmt <file>` |
| `Parsing.parse` | `opa parse --format json <file>` |
| `BundleBuilding.build` | `opa build -b . -o ../out.tar.gz` |
| `WasmBuilding.buildWasm` | `opa build -b -t wasm -e <entrypoint>... -o ../out.tar.gz .` |
| `PartialEvaluation.partial` | `opa eval -b . --format json --partial -u <unknown>...`, with `--disable-inlining`, `--shallow-inlining` and `--nondeterminstic-builtins` for the options |
| `Testing.test` | `opa test -b . --format json`. A failed test gives the exit code 2, and the output still has the results. |

OPA names each module by its path in the bundle, for example `authz/policy.rego`, as rego4k does. Thus the locations
of the errors are the same as in rego4k.

With `--format json`, `opa eval` gives the events of an explanation, but not its text. Thus, for an explanation,
`opa eval` runs one more time with `--format pretty`. That output starts with one line for each event. The explanation
is these lines.

If the binary does not start, or if `opa` fails, the call throws an `OpaException`. Its `errors` are the errors of Rego
that `opa` wrote. Most commands write them as JSON. `opa fmt` and `opa build` write them only as text, for example
`g.rego:3: rego_parse_error: unexpected eof token`. The text has no column, so such an error has the column 0. The message
of the exception holds the output of `opa`.

## The wasm module is deterministic

With the same bundle and the same version of OPA, `buildWasm` gives the same bytes. `opa build -t wasm` writes the path
of each module into the wasm module, for example `authz/policy.rego`. The paths are the same for each call, because
`opa` runs in the directory `bundle` and reads `.`. If the paths held the name of the temporary directory, each call
would give other bytes. A test builds a bundle two times with OPA 1.23.0, and compares the bytes.

A change to the version of OPA can change the wasm module. Thus the hash of a shaken bundle with rebuilt wasm modules
depends on the version of OPA.

## Why it is a separate module

See the [README of `opa`](../README.md#why-the-modules-are-separate).

## Tests

`CommandLineOpaTest` runs the binary in `OPA_BIN` or in `.bench-tools/opa`. Without a binary, the tests that need it do
not run. The tests compare the decisions of rego4k with the decisions of `opa eval -b` on the shaken bundle. One test
removes the Rego from the shaken bundle, so that only the rebuilt wasm module can give the decision.

The contract tests of each capability are in [`verification/capabilities`](../../../verification/capabilities/README.md).

## Dependencies

- [`rego4k-opa-core`](../core/README.md) (`api`).
- No third-party libraries. The module starts the process with the JDK's `ProcessBuilder`.
