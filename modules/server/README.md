# server

The servers of rego4k. The servers are a group of modules:
- The decision server: an http4k server that hosts the policies of bundles, as OPA's server does. An operator chooses
  its modules by the dependencies of the application, so the application gets only the code and the dependencies of
  the parts that it uses.
- The language server (`lsp`): a server for the editors of Rego files. It uses the Language Server Protocol on its
  standard input and output, not HTTP. It is not a module of the decision server.

| Module | Artifact | What it holds |
|---|---|---|
| [`core`](core/README.md) | `rego4k-server-core` | The base: `DecisionServer`, `ServerModule`, `HostedBundles` (the named bundles and their reloads), the plumbing of OPA's REST API (lenses, bodies, errors, OpenAPI with Kondor) and `Mount`. No routes. |
| [`policies`](policies/README.md) | `rego4k-server-policies` | The module `OpaApi`: OPA's Data API, Query API and Compile API, `/health` and `GET /bundles`. |
| [`signing`](signing/README.md) | `rego4k-server-signing` | The module `SignedDecisions`: `/v1/signed/data/...` and the same routes below `/bundles/{name}`. |
| [`debugger`](debugger/README.md) | `rego4k-server-debugger` | The policy debugger in the browser. It runs alone, or as the module `DebuggerModule` below a path of the server. |
| [`shaking`](shaking/README.md) | `rego4k-server-shaking` | The module `TreeShaking`: the dry run of tree shaking for a bundle and its entrypoints, as JSON (`/v1/shaking`) and as a page below `/shaking`. |
| [`docs`](docs/README.md) | `rego4k-server-docs` | The module `ApiDocs`: an HTML page at `/openapi` that shows the OpenAPI descriptions of the server, with a link to the JSON of each. |
| [`lsp`](lsp/README.md) | `rego4k-server-lsp` | The language server for Rego, with lsp4j. Its `main` starts it for an editor. `./gradlew :server-lsp:installDist` writes the start script. |

## The modules of a server

A `DecisionServer` has an authentication filter and a list of `ServerModule`s. A `ServerModule` has a name, the
routes that it adds to the one http4k contract of the server, and a filter that sees each request before the contract.

```kotlin
val bundles = HostedBundles(rego, { Bundle.read(Path.of("bundle")) }, mapOf(BundleName("billing") to { Bundle.read(Path.of("billing")) }))
val server = DecisionServer(
    authentication,
    listOf(
        OpaApi.module(bundles),                          // rego4k-server-policies
        SignedDecisions.module(bundles, signingKey),     // rego4k-server-signing
        DebuggerModule.module(bundles, "/debugger"),     // rego4k-server-debugger
    ),
)
server.asServer(SunHttp(8181)).start()
```

- The authentication filter wraps the routes of each module, and `GET /openapi.json`. The server does not
  authenticate a request itself. For a signed decision, the filter sets `SignedDecisions.principal`.
- `GET /openapi.json` describes the routes of all the modules. The routes of the debugger are not in the contract of
  the server. The debugger has its own description below its path.
- `GET /openapi` is an HTML page of the descriptions, with a link to the JSON of each, if the server has the module
  `ApiDocs.module(listOf("/openapi.json", "/debugger/openapi.json"))` of [`rego4k-server-docs`](docs/README.md). Put it
  first in the list, because it reads the descriptions from the modules after it.
- All the modules use one `HostedBundles`, so they see the same bundles and the same `Rego` with its `RegoCache`.
  `bundles.reload(name)` reads a bundle again.
- To write a module, make a `ServerModule` with contract routes. Use the lenses, the bodies and `ApiError` of
  `rego4k.server.api`. A route that throws an `ApiError` or a `RegoException` gets OPA's error body.
- The routes start at `/`. To serve the server below a path of a host application, use `Mount`:

```kotlin
val application = hostFilter.then(routes("/home" bind GET to home, Mount("/tools/policies/opa", server).route))
```

## In a host application

The modules can run inside a larger application that does more than Rego. The application supplies the bundles, the
`Rego`, the authentication and the layout of its pages, and chooses the paths. This application serves OPA's API
below `/admin/policies/opa`, and the debugger below `/admin/policies/debug` inside its own admin layout:

```kotlin
val bundles = HostedBundles(rego, { Bundle.read(Path.of("bundle")) })
val opa = DecisionServer(Filter.NoOp, listOf(OpaApi.module(bundles)))
val debugger = Debugger(rego, catalog = myCatalog, frame = PageFrame { debugger ->
    head { title("Admin: policies"); link(rel = "stylesheet", href = "/assets/admin.css"); debugger.head(this) }
    body {
        nav { a("/admin") { +"Admin" } }
        ol("breadcrumbs") { li { a("/admin") { +"Admin" } }; li { +"Debug" } }
        main { debugger.content(this) }
    }
})
val application = adminLogin.then(
    routes(
        "/admin" bind GET to adminHome,
        Mount("/admin/policies/opa", opa).route,
        Mount("/admin/policies/debug", debugger).route,
    ),
)
```

- `myCatalog` is a `BundleCatalog` of the application: its bundles, with their modules, data files and example inputs.
  `ServerCatalog` of `rego4k-server-debugger` is the catalog of a `HostedBundles`.
- `PageFrame` writes the page around the debugger. Each action of the debugger patches only its own elements, so
  the navigation and the breadcrumbs stay. See the [README of the debugger](debugger/README.md#put-it-in-your-application).
- `Mount` removes the prefix from each request. The modules and the debugger use no absolute URLs and no global state.

## A budget for each request

The modules evaluate each request with the `Rego` of the `HostedBundles`. If the server evaluates the policies, the
queries or the inputs of people that you do not trust, give that `Rego` a `Budget` (see the README of
[`rego4k-core`](../core/README.md#the-budget-of-an-evaluation)):

```kotlin
val rego = Rego(Builtins.stdlib(Re2Engine), cache = RegoCache(), budget = Budget(time = 2.seconds, steps = 100_000))
val bundles = HostedBundles(rego, { Bundle.read(Path.of("bundle")) })
```

- Each evaluation gets a new meter of the budget: a decision, a signed decision, a query, and each replay of the
  debugger.
- If an evaluation uses more than its budget, OPA's API gives the status 500 and the code `internal_error`, with the
  error `eval_cancel_error` in `errors`. The debugger shows the error.
- The debugger also walks at most 1000000 steps of one replay, because it records each step.

## Choose the modules

Choose the modules with the dependencies of the application:
- Only OPA's REST API: depend on `rego4k-server-policies`. Give the server `OpaApi.module(bundles)`.
- With signed decisions: also depend on `rego4k-server-signing`, and add `SignedDecisions.module(bundles, signingKey)`.
- With the debugger: also depend on `rego4k-server-debugger`, and add `DebuggerModule.module(bundles)`.
- With the dry run of tree shaking: also depend on `rego4k-server-shaking`, and add `TreeShaking.module(bundles)`.
- With the HTML page of the OpenAPI descriptions: also depend on `rego4k-server-docs`, and add `ApiDocs.module()` first.

## Run the server

`rego4k run --server` of [`rego4k-cli-server`](../cli/server/README.md) runs the server with the flags of
`opa run --server`. Flags of rego4k add the other modules. `just server` runs it on a bundle, without signed decisions.

```sh
just server /path/bundle 8181
rego4k run --server -b bundle.tar.gz --with-docs --with-debugger --with-shaking \
  --signing-key leaf.key --signing-algorithm ES256 --signing-chain chain.pem
rego4k run -s -b /path/bundle billing=/path/billing.tar.gz --with-shaking
rego4k run -s -b /path/bundle --budget-time 2s --budget-steps 100000   # a limit for each evaluation
```

## Dependencies

The external dependencies at run time, from `./gradlew :<module>:dependencies --configuration runtimeClasspath`. Each
module also has the external dependencies of the modules that it depends on.

| Module | External dependencies |
|---|---|
| `core` | parser4k and tuples4k (`dev.forkhandles`, through `rego4k-core`), `http4k-core`, `http4k-api-openapi` (with `http4k-api-jsonschema`, `http4k-format-core`, `http4k-realtime-core` and `http4k-security-core`), `http4k-format-kondor-json` (with `kondor-core` and `kondor-outcome`), and the Kotlin standard library. |
| `policies` | No other external dependencies. |
| `signing` | No other external dependencies. `rego4k-signing-signer` uses only the JDK. |
| `debugger` | `kotlinx-html-jvm`, `http4k-web-datastar` (with `values4k`), and `snakeyaml-engine` (through `rego4k-builtins-yaml`, for the builtins of its `main`). |
| `shaking` | No other external dependencies. It uses the components of `debugger`. |
| `docs` | `kotlinx-html-jvm`. The page has no JavaScript, and it loads nothing from a CDN. See [why](docs/README.md#why-a-page-of-our-own). |
| `lsp` | `org.eclipse.lsp4j` (with `org.eclipse.lsp4j.jsonrpc` and gson), and `snakeyaml-engine` (through `rego4k-builtins-yaml`, for the builtins of its `main`). It does not depend on `core` of the server or on http4k. |
