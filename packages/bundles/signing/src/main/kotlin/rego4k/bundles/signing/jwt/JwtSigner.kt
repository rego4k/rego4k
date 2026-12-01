package rego4k.bundles.signing.jwt

import rego4k.bundles.signing.config.BundleSigner
import rego4k.bundles.signing.config.SigningConfig
import rego4k.bundles.signing.files.FileInfo
import rego4k.signing.jws.Jws
import rego4k.signing.algorithms.SignatureAlgorithm
import rego4k.signing.algorithms.SignatureEncoding
import rego4k.values.*

/**
 * OPA's default signer. It makes a JWT with these parts:
 * - The header: `alg`, `typ` (`JWT`) and, if the config has a key ID, `kid`.
 * - The payload: the `files` claim, and the claims of the config. If the config has no claims, it has a `keyid` claim.
 */
object JwtSigner : BundleSigner {
    /** The name of OPA's default signer. OPA writes it in the `plugin` field of `.signatures.json`. */
    override val name = "_default"

    override fun sign(files: List<FileInfo>, config: SigningConfig): String = bundleErrors {
        val algorithm = SignatureAlgorithm.of(config.algorithm)
        val header = Obj.of("alg" to Str(algorithm.name), "typ" to Str("JWT"))
            .let { if (config.keyId.isEmpty()) it else it.with(Str("kid"), Str(config.keyId)) }
        val claims = config.claims ?: if (config.keyId.isEmpty()) Obj.EMPTY else Obj.of("keyid" to Str(config.keyId))
        val payload = claims.with(Str("files"), Arr(files.map { it.toValue() }))
        Jws.encode(header, payload) { algorithm.sign(config.key, it, SignatureEncoding.JWS) }
    }
}
