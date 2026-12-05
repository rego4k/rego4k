# signing

Signatures that prove the output of a policy. Two systems take part in a signed decision, and they share one
cryptography with bundle signing. The modules of this directory hold these parts:

| Module | Artifact | For |
|---|---|---|
| [`utils`](utils/README.md) | `rego4k-signing-utils` | The cryptography that bundle signing and decision signing share: the JWS, the 13 signature algorithms of OPA, the PEM keys and the canonical JSON form of a value. |
| [`verifier`](verifier/README.md) | `rego4k-signing-verifier` | A system that receives signed decisions. It verifies the certificate chain and the signature, and reads the decision. It has no engine, bundles, builtins or http4k. |
| [`signer`](signer/README.md) | `rego4k-signing-signer` | A system that decides. It evaluates a query of a bundle, signs the decision, and can evaluate the query again to reproduce a decision. An upstream system also uses it to sign the input that it sends. |

## The bounded context

A signed decision proves which policy gave which output for which input, when, and for which caller. The format is an
in-toto Statement in a DSSE envelope. The concepts of this directory are the decision, the key, the trust of a verifier,
the certificate chain, the envelope and the statement.

The modules depend on each other in one direction:
1. `utils` depends only on the values and the JSON text of [`rego4k-core`](../core/README.md).
2. `verifier` depends on `utils`. It holds the format: `Decision`, the in-toto Statement and the DSSE envelope.
3. `signer` depends on `verifier`, for the format, and on [`rego4k-bundles-core`](../bundles/core/README.md), for the
   policy and its hash.

[`rego4k-bundles-signing`](../bundles/signing/README.md) signs bundles with `utils`. It stays in `bundles`, because a
signed bundle is a kind of bundle. [`rego4k-server-signing`](../server/signing/README.md) is the module of the decision
server that signs decisions with `signer`.

## Why the verifier is separate and small

A system that receives decisions only verifies them. For example, a payment service gets a signed decision from the
policy service, and an auditor reads the decisions of a year. These systems do not evaluate Rego. Thus the verifier
needs no engine, no bundles, no builtins, no server and no http4k. It has no third-party libraries, and it uses the
cryptography of the JDK.

A small module is easy to review, and it adds few dependencies and few CVEs to the system that receives decisions. A
verifier in another language needs only the format in the [README of the verifier](verifier/README.md).

The `build.gradle.kts` of `verifier` depends only on `utils`. Its `PackageDependenciesTest` checks that the verifier
uses only `utils`, the values and the JSON text of core, and `ProvidedValues` (the provided values that a query read).
The test also checks that the verifier does not use http4k.

## Kotlin packages

The packages of all three modules start with `rego4k.signing`:
- `utils`: `rego4k.signing.jws`, `rego4k.signing.algorithms`, `rego4k.signing.keys`, `rego4k.signing.encodings` and
  `rego4k.signing.errors`.
- `verifier`: `rego4k.signing.verifier`, with `certificates`, `envelopes`, `statements`, `encodings`, `bundles` and
  `errors` below it.
- `signer`: `rego4k.signing.signer`, with `policies` below it.

Thus the name of a package tells which module holds it.
