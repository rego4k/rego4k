# rego4k-signing-utils

`rego4k-signing-utils` holds the cryptography that bundle signing and decision signing share. Both use the same keys and
the same algorithms.

## Contents

- `algorithms/`: `SignatureAlgorithm`, the 13 algorithms of OPA's bundle signatures: `RS256`, `RS384`, `RS512`,
  `PS256`, `PS384`, `PS512`, `ES256`, `ES384`, `ES512`, `HS256`, `HS384`, `HS512` and `EdDSA` (Ed25519).
  `SignatureEncoding` gives the form of an ECDSA signature: `JWS` (`r` and `s` with a fixed length, for bundles) or
  `DER` (for DSSE envelopes, as cosign uses).
- `jws/`: `Jws`, a JWS in compact form, as OPA reads and writes it in `.signatures.json`.
- `keys/`: `Pem`, which reads the PEM keys that OPA reads: PKCS#1, PKCS#8, SEC1, X.509 and certificates.
- `encodings/`: `CanonicalJson`, the canonical JSON form that OPA hashes for a structured file of a signed bundle.
- `errors/`: `SigningException`.

```kotlin
val signature = SignatureAlgorithm.ES256.sign(File("private_key.pem").readText(), data, SignatureEncoding.DER)
val valid = SignatureAlgorithm.ES256.verify(File("public_key.pem").readText(), data, signature, SignatureEncoding.DER)
```

## Why it is a separate module

[`rego4k-bundles-signing`](../../bundles/signing/README.md) signs bundles, and [`rego4k-signing-signer`](../signer/README.md)
signs the output of a query. A team can use the same keys for both. Thus the keys and the algorithms are in one module.
This module does not know bundles or the engine. The verifier of decisions
([`rego4k-signing-verifier`](../verifier/README.md)) also uses it.

## Dependencies

- [`rego4k-core`](../../core/README.md) (`api`), for the values and the JSON text.
- No third-party libraries. The module uses the cryptography of the JDK.
