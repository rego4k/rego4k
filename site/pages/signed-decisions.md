# Signed decisions

rego4k can sign each decision of a policy, so that another system can verify which policy gave which output. The
format is an in-toto Statement in a DSSE envelope, with the predicate type `https://rego4k.dev/decision/v1`. See
[The format of a signed decision](/decision/v1/).

## What a signed decision holds

A reader must be able to prove which policy gave which output for which input, and when. [`rego4k-signing-signer`](modules/signing/signer/README.md) signs the
output of a query. A signed decision holds the output, the timestamp, the provided values that the query read, the
hash of the bundle (`Bundle.hash`), the SHA-256 of the input and of the data, the query or the entrypoint, the
principal that sent the input, the version of rego4k, and whether the query called an impure builtin:

```kotlin sign-and-verify
```

The input and the data are hashed in the canonical JSON form that bundle signing hashes for a structured file. A
decision uses the same keys and the same 13 algorithms as bundle signing ([`rego4k-signing-utils`](modules/signing/utils/README.md)).

We compared a JWS (as in bundle signing), a DSSE envelope, and an in-toto Statement in a DSSE envelope. We chose the
in-toto Statement in a DSSE envelope. It is the format of software attestations, so a team can verify and store
decisions with the tools that it uses for its other attestations. For example, cosign verifies a signed decision with
its public key, and checks the digest of the input. DSSE has no algorithm field to trust, and it signs the payload with
its type. The envelope names the key with `keyid`, and each signature holds the certificate chain of its key (`x5c`,
as in a JWS). Thus a verifier needs only the certificate of an authority that it trusts. It checks the chain at the
timestamp of the decision. Only the output of a query that called no impure builtin can be reproduced. A
`DecisionSigner` with `pure = true` does not sign an impure decision, and `Decision.reproduce` refuses one.
`Decision.reproduce` also refuses a decision that read another version of the time zone data. See the
READMEs of [`rego4k-signing-signer`](modules/signing/signer/README.md) and
[`rego4k-signing-verifier`](modules/signing/verifier/README.md). A system that only receives decisions
needs only [`rego4k-signing-verifier`](modules/signing/verifier/README.md).

An upstream system can also sign the input that it sends, with its own key (`InputSigner`). Then the signed decision
holds the signed input, and one verifier checks the whole chain: the upstream signed this input, and this policy gave
this output for it. See "The chain of authority" in the README of
[`rego4k-signing-verifier`](modules/signing/verifier/README.md#the-chain-of-authority).

## Signed decisions on the server

[`rego4k-server-signing`](modules/server/signing/README.md) adds to the decision server, like OPA's, a route that signs
each decision for the principal of the caller: `POST /v1/signed/data/{path}`. Another system verifies it with only the
certificate of an authority. The caller does not know the provided values before the query, so each signed decision
gives them, and the signature covers them. The plain Data API of the server gives them with `provided=true`. See [Build a decision server](/guides/server/).
