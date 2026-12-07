package rego4k.signing.signer.policies

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.signing.verifier.Sha256
import rego4k.signing.verifier.bundles.BundleName
import rego4k.signing.verifier.inclusions.PolicySource

/**
 * A [Bundle] that [Rego] compiled one time, with its [policy] hash, its [policySource] and its optional [name].
 */
class CompiledBundle @JvmOverloads constructor(
    val compiled: Rego.Policy,
    val policy: Sha256,
    val policySource: PolicySource,
    val name: BundleName? = null,
) {
    companion object {
        /** Compiles [bundle] with [rego], and computes its hash and policy source one time. */
        @JvmStatic
        @JvmOverloads
        fun of(bundle: Bundle, rego: Rego, name: BundleName? = null): CompiledBundle =
            CompiledBundle(bundle.compile(rego), bundle.policyHash(), bundle.policySource(), name)
    }
}
