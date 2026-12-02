# rego4k-server

`rego4k-server` is an http4k server that hosts the policy of a bundle, as OPA's server does. It can also sign each
decision with a private key. Another system then verifies the signed decision with only the certificate of an
authority that it trusts, with no call back to the server. The signed decision names the security principal of the
caller.

## Contents

- `DecisionServer` is an http4k `HttpHandler`. It serves a part of OPA's REST API, and signed decisions.
- `DecisionServer.principal` is the `RequestKey` of the principal of a request. The authentication filter of the
  application sets it.
- `main` runs a server on this computer, to try it. See [Run it](#run-it).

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
cannot be read or compiled, `reload()` throws the error, and the server keeps its policy.

## The API

The server copies these parts of OPA's REST API (OPA 1.23.0), with the same requests, responses, status codes and
error codes:

| Request | Response |
|---|---|
| `GET /health` | `{}` |
| `POST /v1/data/{path}` and `POST /v1/data`, with the body `{"input": ...}` | `{"result": ...}`, or `{}` if the document is undefined. With no input, a `warning` with the code `api_usage_warning`. |
| `POST /v1/query`, with the body `{"query": "...", "input": ...}` | `{"result": [...]}` with the bindings of each solution, or `{}` if there is none. |
| `POST /v1/signed/data/{path}` and `POST /v1/signed/data`, with the body `{"input": ...}` | The signed decision: a DSSE envelope. See [A signed decision](#a-signed-decision). |

The errors have OPA's form: `{"code": ..., "message": ..., "errors": [...]}`.
- A body that is not valid JSON, or that is not a JSON object, gives 400 with the code `invalid_parameter` and Go's message.
- A parse error or a compile error of a query gives 400 with the code `invalid_parameter`. Each error of Rego has its
  code, its message and its location.
- An error of the evaluation, for example a conflict, gives 500 with the code `internal_error`.

These parts of OPA's API are not in the server: the `GET` forms of the Data API and the Query API, the Policy API,
`PUT` and `PATCH` of data, the parameters (for example `pretty`, `explain`, `metrics` and `provenance`), YAML bodies,
gzip, and decision logs. The JSON of an error is not indented. OPA indents it.

## A signed decision

To get a signed decision, send the request of the Data API to `/v1/signed/data/{path}`. The response is the JSON text
of a DSSE envelope with an in-toto Statement, as `rego4k-decisions-signing` makes it. The decision has these facts:
- the entrypoint (the path), the output, and the timestamp of the query;
- the provided values that the query read, for example the version of the time zone data;
- the hash of the bundle, and the SHA-256 of the input and of the data;
- the principal of the caller, from the authentication filter: `{"issuer": ..., "subject": ...}`;
- whether the query called an impure builtin.

The signature holds the certificate chain of the key (`x5c`). The format is in the
[README of `rego4k-decisions-verification`](../decisions/verification/README.md).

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

## How another system verifies a decision

The other system uses [`rego4k-decisions-verification`](../decisions/verification/README.md). It needs only the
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
rego4k-server <bundle> <port> <private key PEM> <certificate chain PEM> <algorithm>
./gradlew :server:run --args="/path/bundle.tar.gz 8181 /path/leaf.key /path/chain.pem ES256"
```

Gradle runs `main` in the directory of the module, so give absolute paths.

- The server has OPA's builtins: `Builtins.stdlib + Builtins.provided + Builtins.impure + Builtins.yaml`.
- It reads the bundle again each 30 s.
- It authenticates nobody. Each signed decision names the principal `{"issuer": "rego4k-server", "subject": "unauthenticated"}`.
  In production, write a `main` that gives `DecisionServer` the authentication filter of the application.

```sh
curl -X POST localhost:8181/v1/signed/data/authz/allow -d '{"input": {"user": "alice"}}'
```

## Tests

- `DataApiOpaTest` sends the same requests to `opa run --server` and to the server, with the same bundle, and compares
  the responses. It needs the opa binary in `OPA_BIN` or in `.bench-tools/opa`.
- `SignedDecisionTest` verifies the signed decisions with the certificate of the root only. A decision does not verify
  with an other authority, with a leaf that expired before the decision, or with a changed principal.
- `ReloadTest` changes the bundle and reloads it.

The certificates of the tests are in `rego4k-decisions-verification`, with the script that made them.

## Dependencies

- [`rego4k-decisions-signing`](../decisions/signing/README.md) (`api`), for the signer and the bundles.
- http4k-core (`org.http4k:http4k-core`, `api`), for `HttpHandler` and `Filter`.
- `rego4k-builtins-stdlib-pure`, `rego4k-builtins-stdlib-provided`, `rego4k-builtins-stdlib-impure` and `rego4k-builtins-yaml` (`implementation`), for the builtins of `main`.
- The server reads and writes JSON with the JSON of core, as OPA does with Go's `encoding/json`. It needs no JSON library.
