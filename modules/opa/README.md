# opa

The capabilities of OPA, as interfaces. OPA is the reference of rego4k, so the interfaces follow the APIs of OPA: its
command line and its REST API. An application writes its code against a capability, and then chooses the engine that
gives it: the `opa` binary, an OPA server, or rego4k in the process. Thus an application can change from OPA to rego4k,
or from rego4k to OPA, with no other change to its code.

| Module | Artifact | For |
|---|---|---|
| [`core`](core/README.md) | `rego4k-opa-core` | The capability interfaces, `Toolchain` and `Opa`, their requests and responses, and `OpaException`. It also has the option of `Bundle.shake` that builds new wasm modules with a `WasmBuilding`. |
| [`command-line`](command-line/README.md) | `rego4k-opa-command-line` | `Opa.cli()`: all the capabilities, with the `opa` binary. It starts a process for each call. |
| [`server`](server/README.md) | `rego4k-opa-server` | `OpaServer`: the capabilities of OPA's REST API, through an http4k `HttpHandler`. |
| [`embedded`](embedded/README.md) | `rego4k-opa-embedded` | `Toolchain.embedded(rego)`: the capabilities that rego4k shares with OPA, with rego4k in the process. |

## The capabilities

Each capability is a small interface in the package `rego4k.opa.capabilities`, with the name of OPA's concept. A
capability takes a `Bundle` for the policy and the data, as `opa eval -b` and an OPA server with a bundle do. The
documents (the input, the data and the results) are rego4k `Value`s.

| Capability | Operation | OPA's command line | OPA's REST API |
|---|---|---|---|
| `Evaluation` | `query(bundle, query, input, options)`: the bindings of each solution | `opa eval -b . <query>` | `POST /v1/query` |
| `Evaluation` | `data(bundle, path, input, options)`: the document at a path of `data` | `opa eval -b . data.<path>` | `POST /v1/data/{path}` |
| `Checking` | `check(bundle)`: the errors of a parse and a compile | `opa check -b .` | none |
| `Formatting` | `format(name, module)`: the formatted text of a module | `opa fmt` | none |
| `Parsing` | `parse(name, module)`: OPA's AST JSON of a module | `opa parse --format json` | none |
| `BundleBuilding` | `build(bundle)`: a Rego bundle | `opa build -b .` | none |
| `WasmBuilding` | `buildWasm(bundle, entrypoints)`: a bundle with wasm modules | `opa build -b -t wasm -e ...` | none |
| `PartialEvaluation` | `partial(bundle, query, input, unknowns, options)`: the queries and the support modules | `opa eval -b . --partial -u ...` | `POST /v1/compile` |
| `Testing` | `test(bundle)`: the result of each test rule | `opa test -b . --format json` | none |

The requests and the responses have the shapes of OPA's REST API:
- `EvalOptions` has the options of an evaluation: `strictBuiltinErrors` (`--strict-builtin-errors`, or the parameter
  `strict-builtin-errors`) and `explain` (`--explain`, or the parameter `explain`). With no `explain`, there is no
  explanation.
- `QueryResponse` is `QueryResponseV1`: `result` has the bindings of each solution, and `explanation` has the lines of
  OPA's text of the trace (`--format pretty`, or the parameter `pretty`).
- `DataResponse` is `DataResponseV1`: `result` is the document, or null if it is undefined. It also has `explanation`.
- `PartialOptions` has the options of a partial evaluation: `disableInlining` (`--disable-inlining`, or the option
  `disableInlining` of the Compile API), `shallowInlining` (`--shallow-inlining`) and `nondeterministicBuiltins`
  (`--nondeterminstic-builtins`, or the option `nondeterministicBuiltins`). The Compile API has no shallow inlining,
  so `OpaServer` throws an `OpaException` for it.
- `PartialResponse` is the `result` of `CompileResponseV1`: `queries` and `support`, as OPA's AST JSON. The JSON of
  `opa eval --partial` names the support modules `modules`.
- `Testing` gives the `TestResult`s of [`rego4k-testing-core`](../testing/core/README.md), as `opa test --format json`
  gives OPA's `tester.Result`s: the location, the package, the name, the outcome, the error, the output of `print` and
  the test cases. The results are in the order of the files and the rows, because OPA runs the tests in parallel.
- A null input is no input. The `Value` `Null` is the JSON `null`.

If OPA or rego4k gives errors of Rego, the operation throws an `OpaException`. Its `errors` are the errors of OPA's
JSON, as `RegoException`s: the code, the message and the location. If the engine cannot run, the `OpaException` has no
`errors`, and its message tells why. `Checking.check` does not throw for the errors of Rego. It gives them.

### The sets of capabilities

An engine is a class that implements the capabilities that it has. Thus the compiler, and not an error at run time, tells
which capabilities an engine has. Two interfaces name the usual sets:
- `Toolchain`: `Evaluation`, `Checking`, `Formatting`, `Parsing`, `BundleBuilding`, `PartialEvaluation` and `Testing`.
  These are the capabilities that rego4k shares with OPA. Write against `Toolchain` to change between OPA and rego4k.
- `Opa`: `Toolchain` and `WasmBuilding`. These are all the capabilities of the `opa` binary.

A function that needs other capabilities names them, for example `fun <E> deploy(engine: E) where E : Evaluation, E : WasmBuilding`.

### The engines

| Capability | `Opa.cli()` | `OpaServer` | `Toolchain.embedded(rego)` |
|---|---|---|---|
| `Evaluation` | yes | yes | yes |
| `Checking` | yes | no | yes |
| `Formatting` | yes | no | yes |
| `Parsing` | yes | no | yes |
| `BundleBuilding` | yes | no | yes |
| `WasmBuilding` | yes | with `withWasm(wasm)` | no: rego4k cannot compile Rego to WebAssembly |
| `PartialEvaluation` | yes | yes (`/v1/compile`) | yes: `Rego.Policy.partial` |
| `Testing` | yes | no | yes: `TestRunner` of `rego4k-testing-core` |

`OpaServer` has the capabilities of OPA's REST API. The REST API cannot check, format, parse, build or test. OPA's server
cannot compile WebAssembly either, so `OpaServer.withWasm(Opa.cli())` adds `WasmBuilding` from the command line.
Before each call, a `BundleActivation` gives the bundle to the server. By default, it uses OPA's Policy API and Data
API. A server that owns its bundle, for example rego4k's server, needs another `BundleActivation`.

```kotlin
fun allowed(engine: Evaluation, bundle: Bundle, input: Value): Boolean =
    engine.data(bundle, "authz/allow", input).result == Bool.TRUE

allowed(Opa.cli(), bundle, input)                                                   // the opa binary
allowed(OpaServer(SetBaseUriFrom(Uri.of("http://localhost:8181")).then(OkHttp())), bundle, input)  // an OPA server
allowed(Toolchain.embedded(Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.yaml)), bundle, input)   // rego4k in the process
```

## Why the modules are separate

The interfaces and the engines are in different modules, so that an application gets only the code of the engine that
it uses:
- `rego4k-opa-core` has no engine. An application or a test can give its own engine, for example a fake.
- `rego4k-opa-command-line` starts a process. Such code is a part of the attack surface that a review must examine.
- `rego4k-opa-server` needs http4k. The application gives the `HttpHandler`, for example an OkHttp client.
- `rego4k-opa-embedded` needs the engine of rego4k and the formatter, and no OPA. It is named after OPA's "embedded"
  use, where an application runs OPA's Go library in its own process. It does not depend on the builtins: the
  application gives the `Rego` with the builtins that it wants, for example `Builtins.Pure.stdlib(regex) + Builtins.yaml`.

The interfaces depend on [`rego4k-bundles-core`](../bundles/core/README.md), because a capability takes a bundle. Thus
`rego4k-bundles-core` cannot depend on them. `Bundle.shake` takes a `WasmModules` option, and `rego4k-opa-core` gives
the option that uses a `WasmBuilding`: `WasmModules.rebuiltBy(wasm)`.

The engines are not in the companion objects of the interfaces, because `rego4k-opa-core` does not depend on the
engines. Each engine module adds its factory to a companion: `Opa.cli()` and `Toolchain.embedded(rego)`.

## The contract tests

The contract tests in [`verification/capabilities`](../../verification/capabilities/README.md) state the behaviour of
OPA 1.23.0 as cases, one time, against the interfaces. Each engine runs each case of the capabilities that it has:
`Opa.cli()`, `OpaServer` against `opa run --server`, `OpaServer` against the REST API of rego4k's server, and
`Toolchain.embedded`. OPA's command line is the reference. A case that an engine does not pass names the engine and the
reason.

## The command line

[`rego4k-cli-opa`](../cli/opa/README.md) is the command line of `opa` with rego4k. Its commands `check`, `fmt`, `parse` and
`build` call the capabilities of `Toolchain.embedded`. `eval` calls `Rego` itself, because `opa eval` prints the value,
the text and the location of each expression, and `Evaluation` gives only the bindings, as OPA's REST API does.

## Later work

- `opa test`: a capability `Testing` that runs the `test_` rules. The `opa test` runner can implement it in rego4k,
  and `Opa.cli()` can implement it with the binary.
