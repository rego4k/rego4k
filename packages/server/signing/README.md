# rego4k-server-signing

`rego4k-server-signing` adds signed decisions to the decision server of [`packages/server`](../README.md). Another
system then verifies a signed decision with only the certificate of an authority that it trusts, with no call back to
the server. The signed decision names the security principal of the caller.

## Contents

- `SignedDecisions.module(catalog, signingKey, signImpure)` is the module `signing`. It signs the decisions of the
  bundles of a `HostedBundles` of [`rego4k-server-policies`](../policies/README.md).
- `SignedDecisions.principal` is the `RequestKey` of the principal of a request. The authentication filter of the
  application sets it.
- `Signers` keeps a `DecisionSigner` for the policy that the catalog gives now. After a reload, the next decision
  makes a new signer.

## An example

```kotlin
val authentication = Filter { next ->
    { request ->
        val token = request.header("Authorization")?.removePrefix("Bearer ")?.let(tokens::verify)   // the application's own check
        if (token == null) Response(UNAUTHORIZED)
        else next(request.with(SignedDecisions.principal of Principal(token.issuer, token.subject)))
    }
}

val catalog = HostedBundles(Rego(Builtins.stdlib + Builtins.yaml, timestamps = InstantSource.system(), cache = RegoCache()), { Bundle.read(Path.of("bundle")) })
val signingKey = SigningKey("decisions-2026", Key(File("leaf.key").readText(), SignatureAlgorithm.ES256), File("chain.pem").readText())
DecisionServer(authentication, listOf(OpaApi.module(catalog), SignedDecisions.module(catalog, signingKey))).asServer(SunHttp(8181)).start()
```

`chain.pem` holds the certificate of the signing key first, then the certificates of the intermediate authorities.
The root can be left out. The leaf certificate must allow signatures: its key usage, if it has one, must have
`digitalSignature`, and its extended key usage, if it has one, must have `codeSigning`.

## A signed decision

The API: see the approved OpenAPI description, [`OpenApiApprovalTest.description.approved`](src/test/kotlin/rego4k/server/signing/OpenApiApprovalTest.description.approved). `OpenApiApprovalTest` compares the description of a server with only this module with it, with okeydoke. If the description changes, the test fails and writes `OpenApiApprovalTest.description.actual` next to it. Examine the difference, then rename the file to approve it.

To get a signed decision, send the request of the Data API to `/v1/signed/data/{path}`, or to
`/bundles/{name}/v1/signed/data/{path}` for a named bundle. The response is the JSON text
of a DSSE envelope with an in-toto Statement, as `rego4k-decisions-signing` makes it. The decision has these facts:
- the entrypoint (the path), the output, and the timestamp of the query;
- the provided values that the query read, for example the version of the time zone data (see
  [The provided values of a decision](#the-provided-values-of-a-decision));
- the hash of the bundle and its name, and the SHA-256 of the input and of the data;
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

## Tests

- `SignedDecisionTest` verifies the signed decisions with the certificate of the root only. A decision does not verify
  with an other authority, with a leaf that expired before the decision, or with a changed principal.
- `SignedBundlesTest` signs the decisions of two bundles, and a decision after a reload. It compares the provided values
  of a signed decision with `provided=true` of the Data API, and examines the OpenAPI description.

The tests use the bundle of the tests of `rego4k-server-policies`. The certificates of the tests are in
`rego4k-decisions-verification`, with the script that made them.

## Dependencies

- [`rego4k-server-policies`](../policies/README.md) (`api`), for the server, the catalog and the plumbing of the contract.
- [`rego4k-decisions-signing`](../../decisions/signing/README.md) (`api`), for the signer. It uses only the JDK.
- For the tests only: the builtins of OPA, okeydoke (`com.oneeyedmen:okeydoke`) for the approval test, and ArchUnit.
