rego4k can sign the hash of everything that went into a decision: its inputs, data, any values provided by the runtime 
like the current time, and the policy itself.

This means we can issue a signed attestation that can be trusted by any consumer that trusts your rego4k app's signing key.

Optionally, the attestation also holds a record of the calls of impure builtins such as `http.send`, so that the decision can be reproduced.

[`rego4k-signing-signer`](/docs/modules/#rego4k-signing-signer) signs each decision as an [in-toto Statement v1](https://github.com/in-toto/attestation/blob/main/spec/v1/statement.md) 
in a [DSSE envelope](https://github.com/secure-systems-lab/dsse). This is the **attestation format** of [SLSA](https://slsa.dev), which supply-chain tools already read.

[cosign](https://docs.sigstore.dev/cosign/), the signing tool of the Sigstore project, can verify the attestation with:

```bash
cosign verify-blob-attestation \
  --key public_key.pem \
  --signature decision.json \
  --type https://rego4k.dev/decision/v3 \
  --insecure-ignore-tlog=true \
  input.json
```

[`rego4k-signing-verifier`](/docs/modules/#rego4k-signing-verifier) is a **client-side** library allowing verification of attestations on the JVM.

[`rego4k-server-signing`](/docs/modules/#rego4k-server-signing) adds an **HTTP route** to the server that takes an input and returns a signed attestation.

[→ Open the signed decisions at demo.rego4k.dev](https://demo.rego4k.dev/signed-decisions).
