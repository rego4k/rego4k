# rego4k-signing-signer

`rego4k-signing-signer` signs the output of a query, so that a reader can prove which policy gave which output for
which input, and when. A verifier checks the signature with
[`rego4k-signing-verifier`](../verifier/README.md). If it has the policy, the input and the data, it can also
evaluate the query again and compare the output.

## Contents

- `Signing` wraps one `Rego`, one `SigningKey` and default `SigningSettings`, and makes a `DecisionSigner` for each
  bundle.
- `SigningSettings` holds the settings of decision signing: `pure`, `recordCalls`, `callFilters`, `runtimeKeys` and
  `dangerouslyRecordWholeRuntime`.
- `DecisionSigner` evaluates a query of the policy in a bundle, and signs the decision with the `SigningKey`.
- `SigningKey` is the private `Key`, its key ID, and the certificate chain of its public key.
- `Decision.reproduce` evaluates the query again at the timestamp of the decision, and compares the output.
- `policies/`: `Bundle.policySource()` gives the source of the policy, the `.rego` files and the `.manifest`, and
  `PolicySource.bundle()` gives a bundle of these files again.
- `SignedDecision` holds a decision and the DSSE envelope that signs it.
- `InputSigner` signs the input of an upstream system for a decision. See [Sign an input](#sign-an-input).

```kotlin
val rego = Rego(Builtins.Pure.stdlib(Re2Engine), clock = InstantSource.system())
val bundle = Bundle.read(Path.of("bundle.tar.gz"))
val data = bundle.data(rego)

// The service that decides
val key = SigningKey("decisions-2026", Key(File("leaf.key").readText(), SignatureAlgorithm.ES256), File("chain.pem").readText())
val signing = Signing(rego, key)
val signer = signing.decision(bundle)
val signed = signer.sign(Query.Entrypoint("authz/allow"), input, data, Principal("https://login.example.com", "billing"))
if (signed.decision.output == Bool.TRUE) allow()
auditLog.write(signed.envelope)

// The auditor
val verifier = DecisionVerifier(Trust.Authorities(File("root.pem").readText(), SignatureAlgorithm.ES256))
val decision = verifier.verify(envelope)          // the certificate chain and the signature
decision.reproduce(bundle, rego, input, data)     // the output, if the auditor has the bundle, the input and the data
```

`chain.pem` holds the certificate of the key first, then the certificates of the intermediate authorities. The root
can be left out. Each signature holds the chain (`x5c`), so that a verifier needs only the certificate of an authority.
If the first certificate does not have the public key of the key, `SigningKey` throws a `DecisionException`. Give
`null` for no chain. Then a verifier needs the public key (`Trust.Keys`).

The last argument of `sign` is the security principal of the system that sent the input, or `null`. The application
authenticates the caller. The signer names the principal in the decision, and does not examine it.

A signer can also name its bundle: `signing.decision(bundle, BundleName("billing"))`. Then each
decision has the name of the bundle with its hash. A server that hosts more than one bundle does this, so that a
verifier knows which policy decided.

You can give default `SigningSettings` to `Signing`, and change them for one bundle with a lambda:
`signing.decision(bundle) { it.copy(pure = true) }`.

The format of a signed decision is in the [README of `rego4k-signing-verifier`](../verifier/README.md).

## Values in a decision

By default, a decision has only the SHA-256 of the input, the data and the policy. The argument `include` of `sign`
also includes their values:

```kotlin
val signed = signer.sign(Query.Entrypoint("authz/allow"), input, data, principal, include = setOf(Inclusion.INPUT, Inclusion.POLICY))
val decision = verifier.verify(signed.envelope)   // checks each value against its SHA-256
decision.reproduce(null, rego, null, data)        // the included policy source and input, and the data of the auditor
```

- `Inclusion.INPUT`: the input.
- `Inclusion.POLICY`: the `.rego` files and the `.manifest` of the bundle. Each reader of the decision sees the
  whole policy. Include it only if the policy has nothing confidential.
- `Inclusion.DATA`: the data that the query got. Each reader of the decision sees all of the data, for example the
  lists of users, the limits, and the keys or tokens in the data files. Include it only if each reader may see all of
  the data.

The signer has no `dangerously` option, because the application gives `include` for each decision itself. A server
that takes `include` from a request needs one: see `Inclusions` of [`rego4k-server-signing`](../../server/signing/README.md#the-values-of-a-signed-decision).
`Decision.reproduce` uses an included value for each item that the caller gives as `null`.

## Sign an input

An upstream system can sign the input that it sends to a decision server. Then the decision server can prove that the
upstream sent this input. `InputSigner` signs an input for one entrypoint, with the time of its clock and a new random
id:

```kotlin
val key = SigningKey("billing-2026", Key(File("billing.key").readText(), SignatureAlgorithm.ES256), File("billing-chain.pem").readText())
val envelope = InputSigner(key).sign(Query.Entrypoint("authz/allow"), input)
val body = JsonWriter.write(Obj.of("input" to input, "signedInput" to JsonReader.parse(envelope)))
// POST body to /v1/signed/data/authz/allow
```

The format of a signed input, and how to make one in another language or with cosign, are in the
[README of `rego4k-signing-verifier`](../verifier/README.md#a-signed-input).

## Provided values and impure queries

**The runtime.** A decision holds the value of `opa.runtime` if the query read it, and an application can put
environment variables or a configuration in it. So the signer gives the query only the keys `version` and `commit` of
the runtime, or the keys of `runtimeKeys`. A read of another key by name stops the query. `dangerouslyRecordWholeRuntime`
gives the query the whole runtime. **The danger:** each reader of a decision then sees each key of the runtime, for
example a password in an environment variable. Turn it on only if the runtime holds nothing secret.

A decision records the provided values that the query read (see
[A builtin is pure, provided or impure](https://rego4k.dev/builtins/#a-builtin-is-pure-provided-or-impure)). `Decision.reproduce` gives the recorded time, local zone and runtime to the query again.
The time zone data cannot be given again. Thus `reproduce` refuses a decision that read another version of the data:

```text
the query read the time zone data 2025b, but this JVM has the time zone data 2026e
```

The signer sets the provided values, so the caller does not know them before the query. The caller gets them from
the decision. `SignedDecision.decision.provided` gives them to the service that decides. The envelope gives them to
each other system, in the predicate (`"provided"`), and the signature covers them:

```kotlin
val signed = signer.sign(Query.Entrypoint("authz/token_valid"), input, data, principal)
signed.decision.provided                          // ProvidedValues(time = 2026-12-01T10:00:00Z)
ProvidedJson.write(signed.decision.provided)      // {"time": "2026-12-01T10:00:00Z"}, as in the predicate

// The auditor, a year later
val decision = verifier.verify(envelope)
decision.provided                                 // the same values, proved by the signature
decision.reproduce(bundle, rego, input, data)     // evaluates the query again at 2026-12-01T10:00:00Z
```

[`rego4k-server-policies`](../../server/policies/README.md) gives the same values in each signed decision. Its plain Data API and
Query API give them with `provided=true`, with no signature.

Only the output of a query that called no impure builtin can be reproduced. The decision records
`calledImpureBuiltin`. A signer with `SigningSettings(pure = true)` does not sign an impure decision, and
`Decision.reproduce` refuses one. A `Rego` with `pure = true` has no impure builtins.

## Why it is a separate module

Most applications do not sign their decisions. Signing needs the engine, bundles and the cryptography of
`rego4k-signing-utils`, so its code is not in core. A system that only receives decisions uses
`rego4k-signing-verifier`, which has no engine.

## Dependencies

- [`rego4k-signing-verifier`](../verifier/README.md) (`api`), for the decision, the envelope and the keys.
- [`rego4k-bundles-core`](../../bundles/core/README.md) (`api`), for the policy and its hash.
- No third-party libraries. The module uses the cryptography of the JDK.
