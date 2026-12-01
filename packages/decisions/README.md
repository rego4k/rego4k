# rego4k-decisions

`rego4k-decisions` signs the output of a query, so that a reader can prove which policy gave which output for which
input, and when. A verifier checks the signature. If it has the policy, the input and the data, it can also evaluate
the query again and compare the output.

## Contents

- `DecisionSigner` evaluates a query of the policy in a bundle, and signs the decision with a `Key`.
- `DecisionVerifier` checks the signature of a signed decision, and gives the `Decision`.
- `Decision.reproduce` evaluates the query again at the timestamp of the decision, and compares the output.
- `Query.Entrypoint` (the value of a rule, for example `authz/allow`) and `Query.Text` (a Rego query) are the queries.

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

## A signed decision

A signed decision is a [DSSE envelope](https://github.com/secure-systems-lab/dsse) that holds an
[in-toto Statement v1](https://github.com/in-toto/attestation/blob/main/spec/v1/statement.md). The subject of the
statement is the input. The predicate is the decision:

```json
{
  "_type": "https://in-toto.io/Statement/v1",
  "subject": [{"name": "input", "digest": {"sha256": "5e8f..."}}],
  "predicateType": "https://github.com/savagematt/rego4k/decision/v1",
  "predicate": {
    "entrypoint": "authz/allow",
    "output": true,
    "timestamp": "2026-12-01T10:00:00.123456789Z",
    "policy": {"sha256": "9a1c..."},
    "data": {"sha256": "4413..."},
    "rego4kVersion": "0.1.0-SNAPSHOT",
    "calledImpureBuiltin": false
  }
}
```

- `entrypoint` or `query`: the query. The output of an entrypoint is the value of the rule. An undefined value has no
  key `output`. The output of a query is an array with the bindings of each solution, as in the result of `opa eval`.
- `timestamp`: the timestamp of the query, from the `InstantSource` of the `Rego`. `time.now_ns` gives it.
- `policy`: `Bundle.hash` with the revision of the manifest (`RevisionHashTreatment.INCLUDED`).
- `input` (the subject) and `data`: the SHA-256 of the canonical JSON form that bundle signing hashes for a structured
  file (`CanonicalJson`). Thus a change to the whitespace or the key order of a JSON document does not change the digest.
- `rego4kVersion`: the version of rego4k. A fix in rego4k can change an output.
- `calledImpureBuiltin`: true if the query called an impure builtin (see "A query result can be reproduced" in the
  [README](../../README.md)). Nobody can reproduce such an output. `Decision.reproduce` refuses it. A
  `DecisionSigner` with `pure = true` does not sign it. A `Rego` with `pure = true` has no impure builtins.

The envelope names the key with its `keyid`. The verifier finds the key by this ID. The key can be a PEM public key, a
certificate or a private key, or the secret of an `HS*` algorithm.

## Why DSSE and in-toto, not a JWS

We compared three formats:
- **A JWS**, as OPA's bundle signatures use. A JWS has the algorithm in its header (`alg`), and a verifier must not
  trust it. The JWS header can name the key (`kid`), hold the certificate chain (`x5c`) or the thumbprint (`x5t#S256`).
  No tool knows what a JWS of a decision means.
- **A DSSE envelope.** It signs the bytes of the payload and their type (the PAE), with no base64 and no header to
  parse first. It has no algorithm field, so the key of the verifier decides the algorithm. The envelope names the key
  with `keyid`. Sigstore (cosign, the Rekor log) and the in-toto tools read DSSE.
- **An in-toto Statement in a DSSE envelope.** This is the format of software attestations, for example SLSA provenance.
  The statement binds the predicate to the digest of a subject. cosign and the in-toto tools verify it with a key.

We chose the in-toto Statement in a DSSE envelope. A team can verify and store decisions with the tools that it uses
for its other attestations. The format is as simple as a JWS. It uses the same keys and the same 13 algorithms as bundle
signing (`rego4k-signing`). One difference: an ECDSA signature has the DER form of DSSE tools, not the JWS form.
cosign v2 verifies a signed decision (`CosignTest`, with `COSIGN_BIN`):

```sh
cosign verify-blob-attestation --key public_key.pem --signature decision.json \
  --type https://github.com/savagematt/rego4k/decision/v1 --insecure-ignore-tlog=true input.json
```

`input.json` must hold the canonical JSON form of the input, because cosign compares its SHA-256 with the subject.

## Why it is a separate module

Most applications do not sign their decisions. Signing needs bundles and the cryptography of `rego4k-signing`, so its
code is not in core.

## Dependencies

- [`rego4k-bundles-core`](../bundles/core/README.md) (`api`), for the policy and its hash.
- [`rego4k-signing`](../signing/README.md) (`api`), for the keys, the algorithms and the canonical JSON.
- No third-party libraries. The module uses the cryptography of the JDK.
