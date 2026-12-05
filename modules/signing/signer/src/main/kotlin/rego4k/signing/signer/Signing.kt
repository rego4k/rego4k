package rego4k.signing.signer

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.signing.signer.policies.CompiledBundle
import rego4k.signing.verifier.bundles.BundleName

/**
 * Signs decisions with one [rego] engine, one [signingKey] and the [default] settings. Reuse one `Signing` for more
 * than one bundle: each call of [decision] compiles a bundle one time and gives a [DecisionSigner] for it.
 *
 * ```
 * val key = SigningKey("decisions-2026", Key(File("private_key.pem").readText(), SignatureAlgorithm.ES256), File("chain.pem").readText())
 * val signing = Signing(Rego.standard(Re2Engine), key)
 * val signer = signing.decision(bundle) { it.copy(pure = true) }
 * val signed = signer.sign(Query.Entrypoint("authz/allow"), input, bundle.data(rego), Principal("https://login.example.com", "billing"))
 * ```
 */
class Signing @JvmOverloads constructor(
    private val rego: Rego,
    private val signingKey: SigningKey,
    private val default: SigningSettings = SigningSettings(),
) {
    /**
     * A [DecisionSigner] for [bundle], with the settings that [settings] gives from [default]. By default, the signer
     * uses [default]. The signer compiles [bundle] one time.
     */
    @JvmOverloads
    fun decision(
        bundle: Bundle,
        settings: (SigningSettings) -> SigningSettings = { it },
    ): DecisionSigner = DecisionSigner(CompiledBundle.of(bundle, rego), rego.runtime, signingKey::sign, settings(default))

    /**
     * A [DecisionSigner] for [bundle] with the [bundleName], and with the settings that [settings] gives from
     * [default]. If [bundleName] is not null, each decision names the bundle, for example in a server that hosts more
     * than one bundle. The signer compiles [bundle] one time.
     */
    @JvmOverloads
    fun decision(
        bundle: Bundle,
        bundleName: BundleName?,
        settings: (SigningSettings) -> SigningSettings = { it },
    ): DecisionSigner = DecisionSigner(CompiledBundle.of(bundle, rego, bundleName), rego.runtime, signingKey::sign, settings(default))
}
