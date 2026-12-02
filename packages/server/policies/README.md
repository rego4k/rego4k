# rego4k-server-policies

`rego4k-server-policies` is an http4k server that hosts the policies of bundles, as OPA's server does. It can also sign each
decision with a private key. Another system then verifies the signed decision with only the certificate of an
authority that it trusts, with no call back to the server. The signed decision names the security principal of the
caller.

## Contents

- `DecisionServer` is an http4k `HttpHandler`. It serves a part of OPA's REST API, and signed decisions, as an http4k
  contract with an OpenAPI description.
- `DecisionServer.principal` is the `RequestKey` of the principal of a request. The authentication filter of the
  application sets it.
- `main` runs a server on this computer, to try it. See [Run it](#run-it).
- `DecisionServer.rego`, `DecisionServer.authentication` and `DecisionServer.bundle(name)` give the `Rego`, the
  authentication filter and the current bundle of a name. [`rego4k-server-debugger`](../debugger/README.md)
  uses them to put the policy debugger on the server, below a path. The server does not depend on the debugger.

## An example

The application gives the server these items:
- a function that reads the bundle. The server calls it at the start and at each `reload()`;
- a `Rego` with the builtins and the `InstantSource` of the timestamps;
- the `SigningKey`: the private key, its key ID, and the certificate chain of its public key;
- the authentication filter. The server does not authenticate requests itself.

```kotlin
val authentication = Filter { next ->
    { request ->
        val token = request.header("Authorization")?.removePrefix("Bearer ")?.let(tokens::verify)   // the application's own check
        if (token == null) Response(UNAUTHORIZED)
        else next(request.with(DecisionServer.principal of Principal(token.issuer, token.subject)))
    }
}

val server = DecisionServer(
    { Bundle.read(Path.of("bundle")) },                         // a directory, or { File("bundle.tar.gz").inputStream().use { Bundle.read(it) } }
    Rego(Builtins.stdlib + Builtins.yaml, timestamps = InstantSource.system()),
    SigningKey("decisions-2026", Key(File("leaf.key").readText(), SignatureAlgorithm.ES256), File("chain.pem").readText()),
    authentication,
)
server.asServer(SunHttp(8181)).start()
```

`chain.pem` holds the certificate of the signing key first, then the certificates of the intermediate authorities.
The root can be left out. The leaf certificate must allow signatures: its key usage, if it has one, must have
`digitalSignature`, and its extended key usage, if it has one, must have `codeSigning`.

To read the bundle again, call `server.reload()`, for example on a timer or when the file changes. If the new bundle
cannot be read or compiled, `reload()` throws the error, and the server keeps its policy. To host more than one bundle,
see [More than one bundle](#more-than-one-bundle).

## The API

The server copies these parts of OPA's REST API (OPA 1.23.0), with the same requests, responses, status codes and
error codes:

| Request | Response |
|---|---|
| `GET /health` | `{}` |
| `POST /v1/data/{path}` and `POST /v1/data`, with the body `{"input": ...}` | `{"result": ...}`, or `{}` if the document is undefined. With no input, a `warning` with the code `api_usage_warning`. |
| `POST /v1/query`, with the body `{"query": "...", "input": ...}` | `{"result": [...]}` with the bindings of each solution, or `{}` if there is none. |
| `POST /v1/signed/data/{path}` and `POST /v1/signed/data`, with the body `{"input": ...}` | The signed decision: a DSSE envelope. See [A signed decision](#a-signed-decision). |

The Data API and the Query API also accept the query parameter `provided`, which OPA does not have. With
`provided=true`, the response also has `provided`: the provided values that the query read. See
[The provided values of a decision](#the-provided-values-of-a-decision). With no parameter, the response is OPA's.

These routes serve the default bundle. See [More than one bundle](#more-than-one-bundle) for the other bundles.

The errors have OPA's form: `{"code": ..., "message": ..., "errors": [...]}`.
- A body that is not valid JSON, or that is not a JSON object, gives 400 with the code `invalid_parameter` and Go's message.
- A parse error or a compile error of a query gives 400 with the code `invalid_parameter`. Each error of Rego has its
  code, its message and its location.
- An error of the evaluation, for example a conflict, gives 500 with the code `internal_error`.

### More than one bundle

The server can host more than one bundle. Each bundle has a `BundleName`, for example `billing`: 1 to 64 ASCII letters,
digits, `.`, `_` and `-`, with a letter or a digit first. The application gives the other bundles in `bundles`:

```kotlin
val server = DecisionServer(
    { Bundle.read(Path.of("bundle")) }, rego, signingKey, authentication,
    bundles = mapOf(BundleName("billing") to { Bundle.read(Path.of("billing")) }),
)
```

- The first bundle is the default bundle, with the name `default` (`DecisionServer.DEFAULT_BUNDLE`). It has the paths
  of OPA's API, for example `/v1/data/{path}`. Thus a client of OPA works with no change.
- Each bundle, the default bundle too, has the same API below `/bundles/{name}`, for example
  `POST /bundles/billing/v1/data/{path}` and `POST /bundles/billing/v1/signed/data/{path}`. We put the name before
  `/v1`, so that the API of a bundle has OPA's paths below a base URL. A client of OPA with the base URL
  `http://host:8181/bundles/billing` gets the bundle `billing`.
- `GET /bundles` lists the bundles: `{"bundles": [{"name": "billing", "revision": "r7", "sha256": "9a1c..."}]}`. The
  `revision` is the revision of the manifest, if it has one. The `sha256` is `Bundle.hash` with the revision: the
  `policy` of a signed decision.
- A bundle that the server does not have gives 404 with the code `resource_not_found`. A name that is not valid
  matches no route, and gives 404 with no body.
- A signed decision names its bundle, next to the hash of the bundle: `"policy": {"sha256": "9a1c...", "bundle":
  "billing"}`. Thus a verifier knows which policy decided.
- `reload(name)` reads the bundle with the name again. Each bundle reloads on its own. If a bundle cannot be read or
  compiled, `reload` throws the error, and that bundle keeps its policy. The other bundles do not change. `reload()`
  reloads the default bundle.
- One `Rego` compiles all the bundles. Give it a `RegoCache`, so that a bundle that did not change compiles only one time.

### The contract and the OpenAPI description

The routes are an http4k contract, with typed lenses for the path, the bodies and the responses (`api/Lenses.kt`).
`GET /openapi.json` is its OpenAPI 3 description. It has each route, an example of each body, the DSSE envelope of a
signed decision, and OPA's error body. The authentication filter also wraps this route.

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

These parts of OPA's API are not in the server: the `GET` forms of the Data API and the Query API, the Policy API,
`PUT` and `PATCH` of data, the parameters (for example `pretty`, `explain`, `metrics` and `provenance`), YAML bodies,
gzip, and decision logs. The JSON of an error is not indented. OPA indents it.

## A signed decision

To get a signed decision, send the request of the Data API to `/v1/signed/data/{path}`. The response is the JSON text
of a DSSE envelope with an in-toto Statement, as `rego4k-decisions-signing` makes it. The decision has these facts:
- the entrypoint (the path), the output, and the timestamp of the query;
- the provided values that the query read, for example the version of the time zone data (see
  [The provided values of a decision](#the-provided-values-of-a-decision));
- the hash of the bundle, and the SHA-256 of the input and of the data;
- the principal of the caller, from the authentication filter: `{"issuer": ..., "subject": ...}`;
- whether the query called an impure builtin.

The signature holds the certificate chain of the key (`x5c`). The format is in the
[README of `rego4k-decisions-verification`](../../decisions/verification/README.md).

A signed decision needs an input, because its subject is the digest of the input. A request with no input gives 400.
If the authentication filter gives a request no principal, the server gives 500.

### Defaults

- **The server does not sign an impure decision.** If the query calls an impure builtin, for example `http.send` or
  `rand.intn`, nobody can reproduce the output. Thus the server gives 500 with the code `internal_error`. To sign such
  decisions, give `signImpure = true`. The decision then has `calledImpureBuiltin: true`. A query that calls only pure
  and provided builtins, for example `time.now_ns`, gets a signature: its decision records the provided values. The unsigned Data API
  evaluates each query, as OPA does.
- **The server trusts the filter.** It does not examine a token or a certificate. The filter is the only place that
  decides who the caller is.
- **Each request goes through the filter**, also `/health`. The filter can let a health check through.

## The provided values of a decision

A query can read provided values: the time, the version of the time zone data, the local zone and the runtime (see
"A builtin is pure, provided or impure" in the [README](../../../README.md)). The server sets them, so a caller does not
know them before the query. To reproduce the output, a caller needs them. A caller gets them in two ways.

**From a signed decision (always).** The predicate of each signed decision has `provided`. The signature covers it.
The payload of the envelope is base64. Its decoded predicate has this form (shortened):

```sh
curl -X POST localhost:8181/v1/signed/data/authz/allow -d '{"input": {"user": "alice"}}'
```

```json
{"payloadType": "application/vnd.in-toto+json", "payload": "eyJfdHlwZSI6...", "signatures": [{"keyid": "decisions-2026", "sig": "MEUCIQD...", "x5c": ["MIIBszCC..."]}]}
```

```json
{"entrypoint": "authz/allow", "output": true, "timestamp": "2026-12-01T10:00:00.123456789Z",
 "provided": {"time": "2026-12-01T10:00:00.123456789Z", "zoneData": "2026e"}, "policy": {"sha256": "9a1c...", "bundle": "default"}, ...}
```

**From the Data API or the Query API, with `provided=true`.** The response also has `provided`, in the same form. It
has a key only for each value that the query read:

```sh
curl -X POST 'localhost:8181/v1/data/authz/allow?provided=true' -d '{"input": {"user": "alice"}}'
```

```json
{"result": true, "provided": {"time": "2026-12-01T10:00:00.123456789Z", "zoneData": "2026e"}}
```

A query that read no provided value has `"provided": {}`. The response of the plain API has no signature. Thus a
caller that must prove the values to another system uses a signed decision.

The keys are `time` (the time of the query), `zoneData` (the version of the time zone data of the JVM), `localZone`
(the zone of `"Local"`) and `runtime` (the value of `opa.runtime`). `ProvidedJson` of
[`rego4k-decisions-verification`](../../decisions/verification/README.md) writes and reads this form.

To reproduce a decision, a verifier does these steps:
1. It verifies the envelope with `DecisionVerifier`. `Decision.provided` gives the provided values.
2. It calls `Decision.reproduce(bundle, rego, input, data)` of
   [`rego4k-decisions-signing`](../../decisions/signing/README.md). This evaluates the query again with the recorded
   time, local zone and runtime. If the JVM has other time zone data, `reproduce` refuses.

With the plain API, a caller reads the values with `ProvidedJson.read`. Then it gives them to `Prepared.result` of
core: `result(input, data, timestamp = time, localZone = localZone, runtime = runtime)`.

## How another system verifies a decision

The other system uses [`rego4k-decisions-verification`](../../decisions/verification/README.md). It needs only the
certificate of the authority and the envelope. It does not need the policy, the engine or http4k:

```kotlin
val verifier = DecisionVerifier(Trust.Authorities(File("root.pem").readText(), SignatureAlgorithm.ES256))
val decision = verifier.verify(envelope)
check(decision.principal == Principal("https://login.example.com", "billing"))
check(decision.output == Bool.TRUE)
```

The verifier checks the chain of the signature to the authority at the timestamp of the decision, and then the
signature. A changed output, input, principal or timestamp gives a `DecisionException`.

## Run it

`main` runs a server on this computer, to try it:

```sh
rego4k-server <bundle> <port> <private key PEM> <certificate chain PEM> <algorithm> [<name>=<bundle> ...]
./gradlew :server-policies:run --args="/path/bundle.tar.gz 8181 /path/leaf.key /path/chain.pem ES256"
```

Gradle runs `main` in the directory of the module, so give absolute paths.

- The server has OPA's builtins: `Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml`.
- The first bundle is the default bundle. Each `<name>=<bundle>` adds a bundle with the name.
- It reads each bundle again each 30 s. A bundle that fails keeps its policy.
- One `Rego` with a `RegoCache` compiles all the bundles.
- It authenticates nobody. Each signed decision names the principal `{"issuer": "rego4k-server", "subject": "unauthenticated"}`.
  In production, write a `main` that gives `DecisionServer` the authentication filter of the application.

```sh
curl -X POST localhost:8181/v1/signed/data/authz/allow -d '{"input": {"user": "alice"}}'
```

## Tests

- `DataApiOpaTest` sends the same requests to `opa run --server` and to the server, with the same bundle, and compares
  the responses. Some requests have a parameter that OPA does not know, or `provided` with a value that is not true. It needs the opa binary in `OPA_BIN` or in `.bench-tools/opa`.
- `SignedDecisionTest` verifies the signed decisions with the certificate of the root only. A decision does not verify
  with an other authority, with a leaf that expired before the decision, or with a changed principal.
- `ReloadTest` changes the bundle and reloads it.
- `OpenApiTest` examines the OpenAPI description, the parameter `provided`, and the two forms of the path of a document.
- `ProvidedParameterTest` asks for the provided values with `provided=true`, and compares them with the provided
  values of the signed decision.
- `BundlesTest` hosts two bundles: the API of each bundle, the list, the name in a signed decision, and the reload of
  each bundle on its own.

The certificates of the tests are in `rego4k-decisions-verification`, with the script that made them.

## Dependencies

- [`rego4k-decisions-signing`](../../decisions/signing/README.md) (`api`), for the signer and the bundles.
- http4k-core (`org.http4k:http4k-core`, `api`), for `HttpHandler` and `Filter`.
- http4k-api-openapi (`org.http4k:http4k-api-openapi`), for the contract and the OpenAPI description. It brings
  `http4k-api-jsonschema`, `http4k-format-core`, `http4k-realtime-core` and `http4k-security-core`.
- http4k-format-kondor-json (`org.http4k:http4k-format-kondor-json`), for the JSON of the OpenAPI description and of
  the error body. It brings [Kondor](https://github.com/uberto/kondor-json) (`kondor-core` and `kondor-outcome`),
  which depends only on the Kotlin standard library.
- `rego4k-builtins-stdlib-pure`, `rego4k-builtins-stdlib-provided`, `rego4k-builtins-stdlib-impure` and `rego4k-builtins-yaml` (`implementation`), for the builtins of `main`.
- The server reads and writes the Rego documents with the JSON of core, as OPA does with Go's `encoding/json`.
