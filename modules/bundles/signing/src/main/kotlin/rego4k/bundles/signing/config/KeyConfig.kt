package rego4k.bundles.signing.config

/**
 * A key that verifies bundle signatures, as in the `keys` section of the OPA configuration:
 * ```yaml
 * keys:
 *   global_key:
 *     algorithm: RS256
 *     key: <PEM public key>
 *     scope: read
 * ```
 * [key] is a PEM key or certificate, or the secret for an `HS*` algorithm. [algorithm] is one of
 * `RS256`, `RS384`, `RS512`, `PS256`, `PS384`, `PS512`, `ES256`, `ES384`, `ES512`, `HS256`, `HS384`, `HS512` and `EdDSA`.
 */
data class KeyConfig @JvmOverloads constructor(val key: String, val algorithm: String = "RS256", val scope: String = "")
