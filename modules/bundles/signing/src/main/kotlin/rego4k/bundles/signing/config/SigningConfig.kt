package rego4k.bundles.signing.config

import rego4k.values.Obj

/**
 * How to sign a bundle, as in the options of `opa build`:
 * - [key]: a PEM private key, or the secret for an `HS*` algorithm (`--signing-key`).
 * - [algorithm]: the signature algorithm (`--signing-alg`). The default is `RS256`.
 * - [keyId]: the key ID. It goes in the `kid` header and, if there are no [claims], in the `keyid` claim.
 * - [claims]: more claims for the JWT, for example `{"scope": "read"}` (`--claims-file`).
 *   If there are claims, the signer does not add a `keyid` claim.
 * - [signer]: a signer plugin. If it is null, the signer is OPA's JWT signer.
 */
data class SigningConfig @JvmOverloads constructor(
    val key: String,
    val algorithm: String = "RS256",
    val keyId: String = "",
    val claims: Obj? = null,
    val signer: BundleSigner? = null,
)
