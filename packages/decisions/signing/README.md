# rego4k-decisions-signing

`rego4k-decisions-signing` signs the output of a query, so that a reader can prove which policy gave which output for
which input, and when. A verifier checks the signature with
[`rego4k-decisions-verification`](../verification/README.md). If it has the policy, the input and the data, it can also
evaluate the query again and compare the output.

## Contents

- `DecisionSigner` evaluates a query of the policy in a bundle, and signs the decision with a `Key`.
- `Decision.reproduce` evaluates the query again at the timestamp of the decision, and compares the output.
- `SignedDecision` holds a decision and the DSSE envelope that signs it.

```kotlin
val rego = Rego(Builtins.stdlib, timestamps = InstantSource.system())
val bundle = Bundle.read(File("bundle.tar.gz").inputStream())
val data = bundle.data(rego)

// The service that decides
val signer = DecisionSigner(bundle, rego, "decisions-2026", Key(File("private_key.pem").readText(), SignatureAlgorithm.ES256))
val signed = signer.sign(Query.Entrypoint("authz/allow"), input, data)
if (signed.decision.output == Bool.TRUE) allow()
auditLog.write(signed.envelope)

// The auditor
val verifier = DecisionVerifier(mapOf("decisions-2026" to Key(File("public_key.pem").readText(), SignatureAlgorithm.ES256)))
val decision = verifier.verify(envelope)          // the signature
decision.reproduce(bundle, rego, input, data)     // the output, if the auditor has the bundle, the input and the data
```

The format of a signed decision is in the [README of `rego4k-decisions-verification`](../verification/README.md).

## Impure queries

Only the output of a pure query can be reproduced (see "A query result can be reproduced" in the
[README](../../../README.md)). The decision records `calledImpureBuiltin`. A `DecisionSigner` with `pure = true` does
not sign an impure decision, and `Decision.reproduce` refuses one. A `Rego` with `pure = true` has no impure builtins.

## Why it is a separate module

Most applications do not sign their decisions. Signing needs the engine, bundles and the cryptography of
`rego4k-signing`, so its code is not in core. A system that only receives decisions uses
`rego4k-decisions-verification`, which has no engine.

## Dependencies

- [`rego4k-decisions-verification`](../verification/README.md) (`api`), for the decision, the envelope and the keys.
- [`rego4k-bundles-core`](../../bundles/core/README.md) (`api`), for the policy and its hash.
- No third-party libraries. The module uses the cryptography of the JDK.
