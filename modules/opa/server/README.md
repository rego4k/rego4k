# rego4k-opa-server

`rego4k-opa-server` gives `OpaServer`: the capabilities of OPA's REST API, through an http4k `HttpHandler`. It works
with `opa run --server`, and with the OPA-compatible API of rego4k's server ([`rego4k-server-policies`](../../server/policies/README.md)).

## Contents

- `OpaServer(http, activation)`: `Evaluation` and `PartialEvaluation`. `http` sends each request to the server. The
  application gives it, for example an OkHttp client with the base URL of the server.
- `OpaServer.withWasm(wasm)`: the same server, with the `WasmBuilding` of another engine, for example `Opa.cli()`.
  OPA's server cannot compile WebAssembly.
- `BundleActivation`: how the bundle of a call gets to the server. `PolicyApiActivation` is the default.
- `OpaHttp.send`: one request of OPA's REST API. An error response becomes an `OpaException` with OPA's errors of Rego.

```kotlin
val http = ClientFilters.SetBaseUriFrom(Uri.of("http://localhost:8181")).then(OkHttp())
val server = OpaServer(http)
val allowed = server.data(bundle, "authz/allow", input).result
val withWasm = server.withWasm(Opa.cli())
```

| Capability | Route |
|---|---|
| `Evaluation.query` | `POST /v1/query`, with `strict-builtin-errors`, `explain` and `pretty` |
| `Evaluation.data` | `POST /v1/data/{path}`, with the same parameters |
| `PartialEvaluation.partial` | `POST /v1/compile` |

The REST API cannot check, format, parse or build a bundle. Thus `OpaServer` does not implement `Checking`,
`Formatting`, `Parsing` or `BundleBuilding`, and the compiler rejects such a call.

OPA's Query API ignores the parameter `strict-builtin-errors`. Thus, with OPA, a builtin error in a query is undefined,
even with `EvalOptions(strictBuiltinErrors = true)`. The Data API obeys the parameter. rego4k's server obeys it in
both APIs.

## The bundle of a call

A capability takes a bundle, but an OPA server holds its own policy and data. Thus, before each call, the
`BundleActivation` gives the bundle to the server, and after the call it removes the bundle again. A server holds one
policy at a time, so the calls of one `OpaServer` run one after the other.

`PolicyApiActivation` loads the bundle with OPA's REST API:
1. It puts each data file at its path of `data`: `PUT /v1/data/{path}`. A YAML file has the content type
   `application/x-yaml`.
2. It puts each module with its path as its ID: `PUT /v1/policies/{id}`. If a module needs a module that is not loaded
   yet, OPA rejects it, and the activation tries it again after the others.
3. After the call, it deletes the modules, and replaces `data` with `{}`.

A server that owns its bundle rejects the Policy API, for example rego4k's server, or OPA with `-b`. For such a server,
give a `BundleActivation` that changes the bundle of the server. The contract tests do this for rego4k's server: the
activation reloads the default bundle of the `HostedBundles`.

## Why it is a separate module

See the [README of `opa`](../README.md#why-the-modules-are-separate). This module needs http4k, and no other module of
`opa` does.

## Tests

The contract tests in [`verification/capabilities`](../../../verification/capabilities/README.md) run `OpaServer`
against `opa run --server`, and against rego4k's server in the process.

## Dependencies

- [`rego4k-opa-core`](../core/README.md) (`api`).
- http4k-core (`org.http4k:http4k-core`, `api`), for `HttpHandler`.
