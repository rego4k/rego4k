package rego4k.bundles.signing.config

/**
 * How to verify the signature of a bundle, as in the `signing` section of an OPA bundle configuration:
 * - [publicKeys]: the keys, by key ID.
 * - [keyId]: the key to use. If it is empty, the verifier uses the `kid` header of the JWT, then its `keyid` claim.
 * - [scope]: the scope that the signature must have. If it is empty, the verifier uses the scope of the key.
 * - [excludeFiles]: the files that the signature does not cover, as patterns of Go's `filepath.Match`, for example `*.wasm`.
 * - [signatureRequired]: if true, a bundle with no `.signatures.json` causes an error.
 * - [verifiers]: the verifier plugins, by the name in the `plugin` field of `.signatures.json`.
 *   A bundle with no plugin uses OPA's JWT verifier.
 */
data class VerificationConfig @JvmOverloads constructor(
    val publicKeys: Map<String, KeyConfig>,
    val keyId: String = "",
    val scope: String = "",
    val excludeFiles: List<String> = emptyList(),
    val signatureRequired: Boolean = true,
    val verifiers: Map<String, BundleVerifier> = emptyMap(),
)
