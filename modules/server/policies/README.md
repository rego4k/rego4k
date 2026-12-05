# rego4k-server-policies

`rego4k-server-policies` holds the module `OpaApi`: OPA's REST API for the bundles that a decision server of
[`modules/server`](../README.md) hosts. The server, the hosted bundles and the plumbing of the API are in
[`rego4k-server-core`](../core/README.md). The signed decisions and the debugger are other modules.

## An example

```kotlin
val bundles = HostedBundles(
    Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.yaml, cache = RegoCache()),
    { Bundle.read(Path.of("bundle")) },                         // a directory, or { File("bundle.tar.gz").inputStream().use { Bundle.read(it) } }
)
DecisionServer(authentication, listOf(OpaApi.module(bundles))).asServer(SunHttp(8181)).start()
```

To read the bundle again, call `bundles.reload()`, for example on a timer or when the file changes. If the new bundle
cannot be read or compiled, `reload()` throws the error, and the server keeps the policy that it has.

## The API

The API: see the approved OpenAPI description, [`OpenApiApprovalTest.description.approved`](src/test/kotlin/rego4k/server/opa/OpenApiApprovalTest.description.approved). `OpenApiApprovalTest` compares the description of a server with this module with it, with okeydoke. If the description changes, the test fails and writes `OpenApiApprovalTest.description.actual` next to it. Examine the difference, then rename the file to approve it.

The module `OpaApi` copies these parts of OPA's REST API (OPA 1.23.0), with the same requests, responses, status codes and
error codes:

| Request | Response |
|---|---|
| `GET /health`, also with `bundles`, `plugins` and `exclude-plugin` | `{}`. The server reads each bundle before it serves, so it is always healthy. |
| `POST /v1/data/{path}` and `POST /v1/data`, with the body `{"input": ...}` | `{"result": ...}`, or `{}` if the document is undefined. With no input, a `warning` with the code `api_usage_warning`. |
| `GET /v1/data/{path}?input=...` and `GET /v1/data` | The same, with the JSON text of the last parameter `input` as the input. With no input, no warning. |
| `POST /v1/query`, with the body `{"query": "...", "input": ...}` | `{"result": [...]}` with the bindings of each solution, or `{}` if there is none. |
| `GET /v1/query?q=...` | The same, with no input. OPA ignores the parameter `input` here. |
| `POST /v1/compile`, with the body `{"query": "...", "input": ..., "unknowns": [...], "options": {...}}` | `{"result": {"queries": [...], "support": [...]}}`: the partial evaluation of the query, as OPA's AST JSON. See [The Compile API](#the-compile-api). |
| `GET /v1/policies` and `GET /v1/policies/{id}` | The modules of the bundle: `{"result": [{"id": "default/authz/policy.rego", "raw": "package authz ..."}]}`. OPA also gives `ast`, the JSON of the compiled module. rego4k does not. |
| `PUT /v1/policies/{id}` and `DELETE /v1/policies/{id}` | 400 with `all paths owned by bundle "default"`, as OPA with a bundle. A delete of a module that does not exist gets 404. |
| `GET /bundles` | The bundles of the server. See [More than one bundle](#more-than-one-bundle). |

The Data API and the Query API read OPA's parameters:
- `pretty`: the JSON is indented by 2 spaces, and ends with a new line.
- `metrics` and `instrument`: the response has `metrics` with the timers of the evaluation, for example
  `timer_rego_query_eval_ns`. With `instrument`, OPA also gives the timers of each operation of the evaluation.
  rego4k does not.
- `provenance` (only the Data API, as in OPA): the version of rego4k and the revision of the bundle. The version is the
  `Implementation-Version` of the jar. rego4k has no commit, time or host of the build, so these are empty.
- `strict-builtin-errors`: an error of a builtin gives 500 with the code `internal_error`, and is not undefined.
- `explain`: the response has `explanation`, the trace of the evaluation in OPA's form `full`, `notes`, `fails` or
  `debug` (see the package `tracers.explanations` of [`rego4k-core`](../../core/README.md)). With `pretty`, it is the
  lines of OPA's text, with the location of each event. Without `pretty`, it is the events as JSON objects, as in OPA:
  `op`, `query_id`, `parent_id`, `type`, `node` (the AST of the node), `locals` and `message`. As in OPA, the Data API
  gives only the `full` explanation of an undefined document, and an error has no explanation. The `node` of a rule
  has the ref of the rule from `data`, and the `index` of each expression is 0. OPA gives the ref in the package, and
  the index in the body.

The Data API and the Query API also accept the query parameter `provided`, which OPA does not have. With
`provided=true`, the response also has `provided`: the provided values that the query read. See
"The provided values of a decision" in the [README of `rego4k-server-signing`](../signing/README.md). With no
parameter, the response is OPA's.

### The Compile API

`POST /v1/compile` evaluates the query partially with `Rego.Policy.partial`. The documents at the `unknowns` are
unknown. With no `unknowns`, the unknown is `input`, as in OPA. An empty list of `unknowns` makes no document unknown.
`options` has OPA's two options: `disableInlining` (a list of refs) and `nondeterministicBuiltins` (a boolean). The
response has no `queries` if the query is never true, and no `support` if there are no support modules.

The Compile API reads the parameters `pretty`, `metrics` and `instrument`. The metrics are `timer_rego_query_parse_ns`
(the read of the body), `timer_rego_partial_eval_ns` and `timer_server_handler_ns`. The partial evaluator has no trace,
so the parameter `explain` gives no `explanation`. OPA gives the trace of the partial evaluation.

The errors are OPA's errors:
- An empty query gives 400 with `missing required 'query' value`. OPA gives this error for a query that is only a
  comment too. rego4k's parser gives a parse error for it.
- A parse error of the query gives 400 with `error(s) occurred while parsing query`, and a compile error gives 400
  with `error(s) occurred while compiling module(s)`.
- An unknown that OPA cannot parse gives 400 with `error(s) occurred while parsing unknowns: ...`. OPA 1.23.0 stops
  the request with a panic for an unknown that is not a ref, for example `1`. rego4k gives the same 400.
- A ref of `disableInlining` that OPA cannot parse gives 500 with the code `internal_error`.

The route `/v1/compile/{path}` of OPA 1.23.0 translates the residual queries to SQL or UCAST filters. rego4k does not
have it.

These routes serve the default bundle. See [More than one bundle](#more-than-one-bundle) for the other bundles.

The errors have OPA's form: `{"code": ..., "message": ..., "errors": [...]}`.
- A body that is not valid JSON, or that is not a JSON object, gives 400 with the code `invalid_parameter` and Go's message.
- A parse error or a compile error of a query gives 400 with the code `invalid_parameter`. Each error of Rego has its
  code, its message and its location.
- An error of the evaluation, for example a conflict, gives 500 with the code `internal_error`.

### Unsafe builtins

A query of the Query API or the Compile API comes from a client, not from the bundle of the server. By default the
module refuses a query that uses `http.send`, at any depth, as OPA does (GHSA-f524-rf33-2jjr). Without this, any caller
could make the server send an HTTP request to any host that the server can reach, and read the response: an internal
service, a cloud metadata endpoint or another host behind the firewall (SSRF).

`OpaApi.module(bundles, unsafeBuiltins)` takes the set of unsafe builtins (`UnsafeBuiltins`, in
[`rego4k-server-core`](../core/README.md)). The default set is `http.send`. To restrict more builtins, give their
names: `UnsafeBuiltins(setOf("http.send", "net.lookup_ip_addr"))`.

To let a trusted caller call `http.send`, give `UnsafeBuiltins.DANGEROUSLY_ALLOW_ALL`. A client query can then call any
builtin. Use it only when every caller of the server is already trusted. Pair it with an http4k `Filter` on the
`http.send` `HttpHandler` (see [`rego4k-builtins-http4k-send`](../../builtins/http4k-send/README.md)) that allows only
the hosts that a query may reach. `rego4k run --server` has the flag `--dangerously-allow-unsafe-queries` for the same opt-out.

### More than one bundle

A server can host more than one bundle. Each bundle has a `BundleName`, for example `billing`: 1 to 64 ASCII letters,
digits, `.`, `_` and `-`, with a letter or a digit first. The application gives the other bundles in a map:

```kotlin
val bundles = HostedBundles(rego, { Bundle.read(Path.of("bundle")) }, mapOf(BundleName("billing") to { Bundle.read(Path.of("billing")) }))
```

- The first bundle is the default bundle, with the name `default` (`HostedBundles.DEFAULT`). It has the paths
  of OPA's API, for example `/v1/data/{path}`. Thus a client of OPA works with no change.
- Each bundle, the default bundle too, has the same API below `/bundles/{name}`, for example
  `POST /bundles/billing/v1/data/{path}`. We put the name before
  `/v1`, so that the API of a bundle has OPA's paths below a base URL. A client of OPA with the base URL
  `http://host:8181/bundles/billing` gets the bundle `billing`.
- `GET /bundles` lists the bundles: `{"bundles": [{"name": "billing", "revision": "r7", "sha256": "9a1c..."}]}`. The
  `revision` is the revision of the manifest, if it has one. The `sha256` is `Bundle.hash` with the revision: the
  `policy` of a signed decision.
- A bundle that the server does not have gives 404 with the code `resource_not_found`. A name that is not valid
  matches no route, and gives 404 with no body.
- `bundles.reload(name)` reads the bundle with the name again. Each bundle reloads on its own. If a bundle cannot be read or
  compiled, `reload` throws the error, and that bundle keeps its policy. The other bundles do not change. `reload()`
  reloads the default bundle.
- One `Rego` compiles all the bundles. Give it a `RegoCache`, so that a bundle that did not change compiles only one time.

### The contract and the OpenAPI description

The routes are an http4k contract, with typed lenses for the path, the bodies and the responses (`api/Lenses.kt`).
`GET /openapi.json` is its OpenAPI 3 description. It has each route of each module, an example of each body, and
OPA's error body. The authentication filter also wraps this route.

```sh
curl -H "Authorization: Bearer alice" localhost:8181/openapi.json
```

The server keeps the behaviour of OPA where a contract is stricter or looser:
- The lenses read the bodies with the JSON of core, as OPA does with Go's `json.Decoder`. A Rego document stays a
  rego4k `Value`. Kondor's parser has other error messages, and it rejects the text after the first JSON value. OPA
  ignores that text.
- A body that a lens cannot read gives OPA's error, not the error of the contract. The lens throws OPA's error, and the
  error renderer of the contract (`ApiErrors`) writes it. An empty query gives 500 with the code `internal_error`, as
  in OPA.
- The lenses do not check the `Content-Type` of a request. OPA does not check it.
- A contract route matches a fixed number of path segments, but the path of a document has any number of parts. Before
  the contract, the server joins the parts into one segment: `/v1/data/authz/allow` becomes `/v1/data/authz%2Fallow`.
  The description has `/v1/data/{path}`. A client that follows it encodes the `/` as `%2F`, and the server accepts
  both forms.
- A request with an other method on a route, for example `GET /v1/data`, gets 404 with no body.
- OPA ignores a query parameter that it does not know. The server ignores it too. The server reads `provided` as OPA
  reads its boolean parameters, for example `metrics`. The value `true` in any case, or `?provided` with no value, is
  true. Each other value is false, with no error. If the parameter has more than one value, one `true` is enough.

Kondor writes the description and the error body (a `JAny` converter). The JSON of an error has the same values as
OPA's JSON, but Kondor does not escape `<`, `>` and `&` as Go does.

These parts of OPA's API are not in the module: the writes of data (`PUT`, `PATCH` and `DELETE`), the Compile API,
the v0 Data API, the configuration and the status, YAML bodies and gzip. The JSON of an error is not indented. OPA
indents it. The compact JSON of a response has no new line at the end. OPA adds one.

Decision logs are out of scope. OPA sends each decision to a log service. A rego4k application logs its decisions
itself, for example in a filter of the server. A signed decision of
[`rego4k-server-signing`](../signing/README.md) is a record that another system can verify.

## Tests

- The contract tests in `contracts/` state OPA's REST API as cases: a request on the bundle of the tests, and the
  status, the body, or the code, the message and the codes of the errors of Rego that OPA 1.23.0 gives.
  `Rego4kContractTest` runs each case against rego4k in the process. `OpaContractTest` runs the same cases against
  `opa run --server`, through an OkHttp client. The bundle is a `.tar.gz` file with the name `default`, so OPA names
  it as rego4k names its default bundle. It runs only if `OPA_BIN` names the opa binary.
- `OpenApiCompatibilityTest` compares `GET /openapi.json` with the community OpenAPI description of OPA
  (`openapi/opa-openapi.yaml`, for OPA 0.28.0, with its source and date): the operations that both have, their
  parameters and their response codes. `OpaDifferences.kt` lists each difference with its reason. Where OPA 1.23.0
  differs from that file, the contract cases win.
- `ReloadTest` changes the bundle and reloads it.
- `OpenApiTest` examines the OpenAPI description, the parameter `provided`, and the two forms of the path of a document.
- `ProvidedParameterTest` asks for the provided values with `provided=true`.
- `BundlesTest` hosts two bundles: the API of each bundle, the list, and the reload of each bundle on its own.

## Dependencies

- [`rego4k-server-core`](../core/README.md) (`api`), for the server, the hosted bundles and the plumbing of the API.
- http4k-format-kondor-json (`org.http4k:http4k-format-kondor-json`), for the JSON of the list of the bundles.
- For the tests only: the builtins of OPA (also `rego4k-builtins-yaml`, to read `opa-openapi.yaml`), the OkHttp client of
  http4k (`org.http4k:http4k-client-okhttp`) for `OpaContractTest`, okeydoke (`com.oneeyedmen:okeydoke`) for the approval
  test, and ArchUnit.
