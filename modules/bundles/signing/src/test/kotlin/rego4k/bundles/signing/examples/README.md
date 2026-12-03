# Example signed bundles for the tests

- `bundle-dir/` is the bundle that the signed bundles hold. It is a copy of the example in `rego4k-bundles-core`.
- `keys/` has keys that `openssl` made for these tests only:
  - RSA 2048: `rsa-private.pem` (PKCS#8), `rsa-private-pkcs1.pem`, `rsa-public.pem` (X.509), `rsa-public-pkcs1.pem` and `rsa-cert.pem`.
  - EC P-256, P-384 and P-521: `ec256-*`, `ec384-*` and `ec512-*`, each as a PKCS#8 private key, a SEC1 private key and a public key.
  - Ed25519: `ed25519-private.pem` (PKCS#8) and `ed25519-public.pem`.
  - RSA 512: `rsa512-private.pem`. Go rejects it, because it has less than 1024 bits.
  - `hmac-secret.txt` is the secret for `HS256`, `HS384` and `HS512`.
- `signed/<ALGORITHM>.tar.gz` is the output of OPA 1.23.0, for each of the 13 algorithms:
  `opa build -b bundle-dir --signing-key <key> --signing-alg <ALGORITHM> -o signed/<ALGORITHM>.tar.gz`.
  The key ID is `default`, because `opa build` uses it.
- `signed/RS256-scope.tar.gz` also has the claims `{"scope": "read", "keyid": "global_key"}` (`--claims-file`).
