# rego4k-bundles-signing

`rego4k-bundles-signing` verifies and signs OPA bundles, with the same format and the same options as OPA.

## Contents

- `SignedBundle.read` reads a signed bundle and verifies it, as OPA does with a `signing` configuration.
  It checks the JWT in `.signatures.json`, the key ID, the scope, and the digest of each file.
- `Bundle.writeSigned` writes a signed bundle, as `opa build --signing-key` does. OPA can verify it.
- `VerificationConfig` and `SigningConfig` have the options of OPA: keys by key ID, the scope, `exclude_files`,
  optional signatures, more claims, and signer and verifier plugins.

These algorithms are supported, as in OPA: `RS256`, `RS384`, `RS512`, `PS256`, `PS384`, `PS512`, `ES256`, `ES384`,
`ES512`, `HS256`, `HS384`, `HS512` and `EdDSA` (Ed25519). The keys are PEM keys (PKCS#1, PKCS#8, SEC1, X.509 and certificates),
or a secret for `HS*`.

```kotlin
val config = VerificationConfig(mapOf("global_key" to KeyConfig(File("public_key.pem").readText(), "RS256")))
val bundle = SignedBundle.read(File("bundle.tar.gz").inputStream(), config, rego)

bundle.shake(rego, "authz/allow").bundle.writeSigned(out, SigningConfig(File("private_key.pem").readText(), keyId = "global_key"), rego)
```

## Why it is a separate module

Most applications load bundles that they trust, and they do not need signatures. Signing is optional, so its code is
not in [`rego4k-bundles-core`](../core/README.md). If signing needs a dependency in the future, only this module gets it.

## Dependencies

- [`rego4k-bundles-core`](../core/README.md) (`api`).
- [`rego4k-signing-utils`](../../signing/utils/README.md) (`api`): the JWS, the signature algorithms, the PEM keys and the canonical JSON.
  Other modules use the same keys and algorithms.
- No third-party libraries. The module uses the cryptography of the JDK.
