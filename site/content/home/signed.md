When another team asks what your policy decided, the answer is a log line, and they must trust the system that wrote it.

[`rego4k-signing-signer`](/docs/modules/#rego4k-signing-signer) signs each decision as an [in-toto Statement v1](https://github.com/in-toto/attestation/blob/main/spec/v1/statement.md) in a [DSSE envelope](https://github.com/secure-systems-lab/dsse). This is the **attestation format** of [SLSA](https://slsa.dev), which supply-chain tools already read.

- The **subject** is the SHA-256 of the input.
- The **predicate type** is `https://rego4k.dev/decision/v1`.
- The **predicate** holds the entrypoint, the output, the time, the hashes of the policy bundle and the data, the provided values that the query read, and the principal that sent the input.

[cosign](https://docs.sigstore.dev/cosign/), the signing tool of the Sigstore project, **verifies** it with `verify-blob-attestation --type https://rego4k.dev/decision/v1`. [`rego4k-signing-verifier`](/docs/modules/#rego4k-signing-verifier) verifies it in a **JVM** with only the certificate of your authority.

A verifier can **evaluate the query again** with the same provided values and get the same output. [`rego4k-server-signing`](/docs/modules/#rego4k-server-signing) adds a **route** to the server that signs each decision for the principal of the caller.
