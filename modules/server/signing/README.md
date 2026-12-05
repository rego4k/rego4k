# rego4k-server-signing

`rego4k-server-signing` adds signed decisions to the decision server of [`modules/server`](../README.md). Another
system then verifies a signed decision with only the certificate of an authority that it trusts, with no call back to
the server. The signed decision names the security principal of the caller.

## Contents

- `SignedDecisions.module(catalog, signingKey, dangerouslySignImpureDecisions, signedInputs, inclusions)` is the module `signing`. It signs
  the decisions of the bundles of a `HostedBundles` of [`rego4k-server-policies`](../policies/README.md).
- `Inclusions` says which values a signed decision can include, and which values it includes by default. `include` is
  the lens of the query parameter `include`. See [The values of a signed decision](#the-values-of-a-signed-decision).
- `SignedDecisions.principal` is the `RequestKey` of the principal of a request. The authentication filter of the
  application sets it.
- `Signers` keeps a `DecisionSigner` for the policy that the catalog gives now. After a reload, the next decision
  makes a new signer.
- `SignedDataRequest` is the body of a request: the body of the Data API, with the optional `signedInput`.
- `inputs/`: `SignedInputs`, how the module accepts the signed input of an upstream system, and `SeenIds`, the ids of
  the signed inputs that the server accepted. See [Signed input from an upstream](#signed-input-from-an-upstream).

## An example

```kotlin
val authentication = Filter { next ->
    { request ->
        val token = request.header("Authorization")?.removePrefix("Bearer ")?.let(tokens::verify)   // the application's own check
        if (token == null) Response(UNAUTHORIZED)
        else next(request.with(SignedDecisions.principal of Principal(token.issuer, token.subject)))
    }
}

val catalog = HostedBundles(Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.yaml, clock = InstantSource.system(), cache = RegoCache()), { Bundle.read(Path.of("bundle")) })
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
of a DSSE envelope with an in-toto Statement, as `rego4k-signing-signer` makes it. The decision has these facts:
- the entrypoint (the path), the output, and the timestamp of the query;
- the provided values that the query read, for example the version of the time zone data (see
  [The provided values of a decision](#the-provided-values-of-a-decision));
- the hash of the bundle and its name, the SHA-256 of the policy source, and the SHA-256 of the input and of the data;
- the values of the input, the data and the policy source, if the server allows them and the request asks for them
  (see [The values of a signed decision](#the-values-of-a-signed-decision));
- the principal of the caller, from the authentication filter: `{"issuer": ..., "subject": ...}`;
- whether the query called an impure builtin;
- the signed input of an upstream, if the request had one (see
  [Signed input from an upstream](#signed-input-from-an-upstream)).

The signature holds the certificate chain of the key (`x5c`). The format is in the
[README of `rego4k-signing-verifier`](../../signing/verifier/README.md).

A signed decision needs an input, because its subject is the digest of the input. A request with no input gives 400.
If the authentication filter gives a request no principal, the server gives 500.

### Defaults

- **The server does not sign an impure decision without a record of its calls.** If the query calls an impure builtin,
  for example `http.send` or `rand.intn`, nobody can reproduce the output without a record of the calls (see
  `dangerouslyAllowCallsInAttestations` below). Thus the server gives 500 with the code `internal_error`. To sign such
  decisions, give `dangerouslySignImpureDecisions = true`. The decision then has `calledImpureBuiltin: true`. **The danger:**
  an auditor cannot find a wrong output, for example after another service gave a false response to `http.send`. Turn it
  on only if the readers of the decisions trust the server and those services, and do not need to reproduce the output.
  A query that calls only pure and provided builtins, for example `time.now_ns`, gets a signature: its decision records the provided values. The unsigned Data API
  evaluates each query, as OPA does.
- **The server trusts the filter.** It does not examine a token or a certificate. The filter is the only place that
  decides who the caller is.
- **Each request goes through the filter**, also `/health`. The filter can let a health check through.

## The values of a signed decision

By default, a signed decision holds only the SHA-256 of the input, of the data and of the policy. The server can also
include their values, so that a reader has the facts of the decision without a call to the server. `Inclusions` is the
configuration:

```kotlin
val inclusions = Inclusions(allowInputInAttestations = true, default = setOf(Inclusion.INPUT))
SignedDecisions.module(catalog, signingKey, inclusions = inclusions)
```

`Inclusions` has these options. Each is false by default:
- `allowInputInAttestations`: a request can ask for the input. The caller sent the input, so it learns nothing new.
  Turn it on if each reader of the decisions may see the input.
- `dangerouslyAllowPolicyInAttestations`: a request can ask for the source of the policy, the `.rego` files and the
  `.manifest` of the bundle. **The danger:** each caller of the route, and each system that later reads a decision,
  sees the whole policy. This includes its rules, its exceptions, and each name, limit or address in the Rego. Some
  teams keep their Rego confidential. Turn it on only if the policy has nothing confidential, for example an
  open-source policy or a demo.
- `dangerouslyAllowDataInAttestations`: a request can ask for the data that the query got, the whole data document.
  **The danger:** each caller of the route, and each system that later reads a decision, sees all of the data. For
  example, it sees the lists of users, the limits, and the keys or tokens in the data files. A caller can ask for a
  decision only to read the data. Turn it on only if each caller may see all of the data, or if the data holds nothing
  secret.
- `dangerouslyAllowCallsInAttestations`: the server records the calls of impure builtins of each query, for example
  `http.send`, and a request can ask for the record with `calls`. The policy then gets only what the record holds, on
  each request, so a caller cannot change what the policy sees. A decision with the record can be reproduced. **The
  danger:** the server sends requests with its own credentials, so each caller of the route, and each system that later
  reads a decision, sees what those requests got, for example a response body of an internal service. The default
  filters never record an `Authorization` header, a cookie, the query of a URL or the key of a signed token. Turn it on
  only if each caller may see the responses of the services that the policies call.
- `default`: the values of a decision for a request with no parameter `include`. The server must allow each of them.
  If it does not, the constructor throws an `IllegalArgumentException`.

A request selects the values with the query parameter `include`, a list of `input`, `data`, `policy` and `calls` with a comma
between them. An empty value asks for no values. Without the parameter, the decision has the `default` values:

```sh
curl -X POST 'localhost:8181/v1/signed/data/authz/allow?include=input,policy' -d '{"input": {"user": "alice"}}'
```

A request for an item that the server does not allow, or for an unknown item, gets 400 with the code
`invalid_parameter`. The server never includes more than its options allow, whatever a request asks:

| Request | The message |
|---|---|
| `?include=data` on a server without `dangerouslyAllowDataInAttestations` | `include: the server does not include data in a signed decision. It allows only input and policy` |
| `?include=input` on a server that allows no values | `include: the server does not include input in a signed decision. It includes no values` |
| `?include=secrets` | `include: 'secrets' is not an item of a decision. The items are input, data, policy, calls` |

A verifier checks each value against its SHA-256 (see
[Values in a signed decision](../../signing/verifier/README.md#values-in-a-signed-decision)). A decision with the
input, the data and the policy source reproduces itself with no other file.

## Signed input from an upstream

Without a signed input, a decision proves what the policy decided, and the principal shows who sent the request. But
nobody outside the system can check the principal later: only the server says it. A signed input closes this gap. The
upstream system that makes the input signs it with its own key. The server verifies that signature, and the signed
decision holds the whole signed input. Then one verifier with the two trusts can check the whole chain:
1. The upstream with the key `billing-2026` signed this input for `authz/allow` at 10:00:00.
2. The decision server, with the bundle of this hash, gave `true` for the same input at 10:00:01.

To accept signed inputs, give `SignedInputs` to the module:

```kotlin
val upstreams = Trust.Keys(mapOf("billing-2026" to Key(File("billing.pub").readText(), SignatureAlgorithm.ES256)))
SignedDecisions.module(catalog, signingKey, signedInputs = SignedInputs(upstreams))
```

`SignedInputs` has these options:
- `upstreams`: the keys (`Trust.Keys`) or the authorities (`Trust.Authorities`) of the upstreams that the server trusts.
  The application gives them, as it gives the signing key of the server.
- `required`: if true (the default), the server refuses a request with no signed input. If false, the server signs a
  decision with no signed input for such a request. With no `SignedInputs`, the module ignores `signedInput`.
- `window`: the server accepts a signed input only if its timestamp is at most this time before or after the time of
  the server. The default is 5 minutes.
- `seenIds`: the ids of the signed inputs that the server accepted. The default keeps at most 100000 ids in memory.

The upstream sends the input as before, and its signed input next to it in the body. The signed input is a JSON
object, not a string:

```sh
curl -X POST localhost:8181/v1/signed/data/authz/allow -H 'Authorization: Bearer ...' \
  -d '{"input": {"user": "alice"}, "signedInput": {"payloadType": "application/vnd.in-toto+json", "payload": "eyJfdHlwZSI6...", "signatures": [{"keyid": "billing-2026", "sig": "MEUCIQ..."}]}}'
```

We put the signed input in the body, not in a header. The body is JSON already, and an envelope can be larger than the
limit of a header. The input stays in `input`, as in OPA's Data API, so that a client changes as little as possible. The
signed input holds only the SHA-256 of the input. Thus a decision does not hold the input itself.

The server refuses a request with 400 and the code `invalid_parameter` for each of these faults. The message starts
with `the signed input is not valid:`, and then gives the reason:

| Fault | The reason in the message |
|---|---|
| No signed input, and the server requires one | `the request has no signedInput, and the server requires one` |
| The envelope or its statement is not valid | for example `the envelope is not a JSON object` |
| No signature verifies with the upstreams (a wrong key, or a changed payload) | `no signature of the envelope verifies: ...` |
| The input is not the input that the upstream signed | `the SHA-256 of the input is ..., but the signed input is for the input ...` |
| The path is not the entrypoint that the upstream signed | `the signed input is for the entrypoint 'authz/allow', not for the entrypoint '...'` |
| The timestamp is too early | `it expired: the upstream signed it at ..., and the server accepts it until ...` |
| The timestamp is too late | `the upstream signed it at ..., after the time of the server, ...` |
| The server accepted the same id before | `the server accepted a signed input with the id ... before` |

### Replay protection is best effort

The server keeps the id of each signed input that it accepted, until the signed input expires. It refuses a signed
input whose id it has. The default store is in the memory of one process. Thus a second server process, or a restart,
does not know the ids. A full store deletes the id that expires first. Thus give a `SeenIds(maxIds)` larger than the
number of signed inputs that the server accepts in two windows (10 minutes by default).

A deployment with many servers gives all of them one shared store. `SeenIds` is an interface with one function,
`add(id, expires, now)`. It gives false if the store has the id. For example, a Redis store does
`SET id 1 NX PXAT expires`.

### The principal and the signer of the input

The decision names both. The principal comes from the authentication filter of the application, as before. It is the
system that sent the request, for example a gateway. The signer of the input is the upstream that made the input. The
verifier gives its key ID, and its certificate chain if the trust has authorities. The two can be the same system, or
different systems. The server does not compare them.

The format of a signed input, how to make one in another language, and how a verifier checks the chain are in the
[README of `rego4k-signing-verifier`](../../signing/verifier/README.md#a-signed-input).

## How another system verifies a decision

The other system uses [`rego4k-signing-verifier`](../../signing/verifier/README.md). It needs only the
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
[A builtin is pure, provided or impure](https://rego4k.dev/builtins/#a-builtin-is-pure-provided-or-impure)). The server sets them, so a caller does not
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
[`rego4k-signing-verifier`](../../signing/verifier/README.md) writes and reads this form.

To reproduce a decision, a verifier does these steps:
1. It verifies the envelope with `DecisionVerifier`. `Decision.provided` gives the provided values.
2. It calls `Decision.reproduce(bundle, rego, input, data)` of
   [`rego4k-signing-signer`](../../signing/signer/README.md). This evaluates the query again with the recorded
   time, local zone and runtime. If the JVM has other time zone data, `reproduce` refuses.

With the plain API, a caller reads the values with `ProvidedJson.read`. Then it gives them to `Prepared.result` of
core: `result(input, data, timestamp = time, localZone = localZone, runtime = runtime)`.

## Tests

- `SignedDecisionTest` verifies the signed decisions with the certificate of the root only. A decision does not verify
  with an other authority, with a leaf that expired before the decision, or with a changed principal.
- `SignedInputsTest` sends signed inputs to a server that requires them. A verifier checks the whole chain. The server
  refuses a missing signed input, a replay, another input, another path, a wrong key, a changed envelope and a time
  outside the window. A server with an optional signed input, and a server that ignores it, also sign.
- `SeenIdsTest` examines the ids in memory: a replay, an id that expired, and a full store.
- `IncludedValuesTest` asks for values within the options of the server, and for values that the server does not
  allow. A decision with all its values reproduces itself.
- `SignedBundlesTest` signs the decisions of two bundles, and a decision after a reload. It compares the provided values
  of a signed decision with `provided=true` of the Data API, and examines the OpenAPI description.

The tests use the bundle of the tests of `rego4k-server-policies`. The certificates of the tests are in
`rego4k-signing-verifier`, with the script that made them.

## Dependencies

- [`rego4k-server-policies`](../policies/README.md) (`api`), for the server, the catalog and the plumbing of the contract.
- [`rego4k-signing-signer`](../../signing/signer/README.md) (`api`), for the signer. It uses only the JDK.
- For the tests only: the builtins of OPA, okeydoke (`com.oneeyedmen:okeydoke`) for the approval test, and ArchUnit.
