# rego4k-server-core

`rego4k-server-core` is the base of the decision server of [`modules/server`](../README.md): an http4k `HttpHandler`
that hosts bundles and joins the routes of the other modules of the server. It has no routes of its own. The other modules of the server add their routes to it.

## Contents

- `DecisionServer(authentication, modules)` is an http4k `HttpHandler`. It puts the routes of all its modules in one
  http4k contract, behind the authentication filter of the application, and `GET /openapi.json` describes them.
- `ServerModule` is a part of a server: a name, contract routes, and a filter that sees each request before the
  contract. The filter can join the parts of a path (`DocumentPaths`) or serve the requests below a path.
- `HostedBundles(rego, default, others)` holds the named bundles of a server. It reads a bundle again at
  `reload(name)`, or on an interval with `reloadEvery(period, scheduler, failed)` on the `ScheduledExecutorService` of
  the application. `host(name, read)` hosts a new bundle while the server runs, for example a bundle that a user
  makes in the demo. `HostedPolicy` is the compiled policy and the data of one load of a bundle.
- `rego4k.server.api` is the plumbing of OPA's REST API for the modules: the lenses, the request bodies, the
  descriptions of the errors, `DocumentPaths` and `ApiError` with OPA's error body.
- `Mount(prefix, handler)` serves a handler below a path of a host application.
- `Tokens(stylesheets)` (`styles/`) are the design tokens of the pages of the modules: the debugger, the tree shaking
  page and the page of the OpenAPI descriptions. `tokens.css` lists each custom property for a colour, a font and a
  radius, with a light and a dark theme. A host gives its own stylesheets, which the pages load after the default
  tokens, so that a rule of the host changes any token. See "Your own look" in the README of `rego4k-server-debugger`.
- `RequestSizeLimit(maxBytes)` (`filters/`) rejects a request with a body of more than `maxBytes` with 413. It reads at
  most `maxBytes` and one byte, also without a `Content-Length`. Put it in front of a server on the internet.

## A module

A module is a value: its name, its contract routes and its filter. This module serves `POST /v1/echo/{path}`:

```kotlin
val echo = ServerModule(
    "echo",
    listOf("/v1/echo" / documentPath meta { receivingDataRequest(); describeErrors() } bindContract POST to { path ->
        { request -> Response(OK).with(document of Value.of("path" to path)) }
    }),
    DocumentPaths.joined("/v1/echo"),
)
DecisionServer(authentication, listOf(echo)).asServer(SunHttp(8181)).start()
```

A contract route matches a fixed number of path segments, but the path of a document has any number of parts. The
filter `DocumentPaths.joined("/v1/echo")` joins the parts into one segment before the contract, and the lens
`documentPath` reads it. A route that throws an `ApiError` or a `RegoException` gets OPA's error body.

## Mount below a path

The routes of a server start at `/`. A host application serves the server below a path of its own with `Mount`:

```kotlin
val application = hostFilter.then(routes("/home" bind GET to home, Mount("/admin/policies/opa", server).route))
```

`Mount` removes the prefix from each request, and redirects a request to the prefix itself to the prefix with a `/`.
The host can put its own filters around it.

## Tests

- `DecisionServerTest` runs a server with a test module (`EchoModule`): the filter of the module, the authentication
  filter, the OpenAPI description, OPA's error bodies and the names of the modules.
- `HostedBundlesTest` reads two bundles, reloads each on its own, also on an interval, and hosts a new bundle. A bundle that fails keeps
  its policy.
- `TokensTest` checks the order of the tokens and the stylesheets of a host, the two rules of the dark theme, and the
  check that a stylesheet takes each colour, font and radius from a token (`Tokens.literals`).
- `MountTest` mounts a server below a path of a host, next to an other route and behind a filter of the host.

## Dependencies

- [`rego4k-core`](../../core/README.md) and [`rego4k-bundles-core`](../../bundles/core/README.md) (`api`).
- [`rego4k-signing-verifier`](../../signing/verifier/README.md) (`api`), for `BundleName` and `Query`. It
  has no engine and no signer.
- http4k-core (`org.http4k:http4k-core`, `api`) and http4k-api-openapi (`org.http4k:http4k-api-openapi`, `api`), for
  the routes, the contract and the OpenAPI description.
- http4k-format-kondor-json (`org.http4k:http4k-format-kondor-json`), for the JSON of the OpenAPI description and of the
  error body, with [Kondor](https://github.com/uberto/kondor-json).
- For the tests only: [`rego4k-builtins-stdlib-pure`](../../builtins/stdlib-pure/README.md) and ArchUnit.
