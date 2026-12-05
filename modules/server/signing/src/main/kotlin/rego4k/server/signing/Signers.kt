package rego4k.server.signing

import rego4k.optins.Rego4kVolatile
import rego4k.server.api.errors.ApiError
import rego4k.server.bundles.HostedBundles
import rego4k.server.bundles.HostedPolicy
import rego4k.signing.signer.DecisionSigner
import rego4k.signing.signer.SignedDecision
import rego4k.signing.signer.Signing
import rego4k.signing.signer.SigningKey
import rego4k.signing.signer.SigningSettings
import rego4k.signing.verifier.Principal
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.bundles.BundleName
import rego4k.signing.verifier.inclusions.Inclusion
import rego4k.signing.verifier.inputs.SignedInput
import rego4k.values.Value
import java.util.concurrent.ConcurrentHashMap

/**
 * The signers of the [bundles], with the [signingKey]. A signer names its bundle in each decision. If
 * [pure] is true, it does not sign a decision of a query that called an impure builtin, unless the decision holds a
 * complete record of the calls. If [recordCalls] is true, a signer records the calls of each query (see `SigningSettings`).
 *
 * A signer holds the compiled policy and the hash of one bundle. Each bundle has the signer of the policy that the
 * [bundles] give now. After a reload, they give a new policy, and the next decision makes a new signer.
 */
@Rego4kVolatile class Signers(private val bundles: HostedBundles, signingKey: SigningKey, pure: Boolean, recordCalls: Boolean = false) {
    private class Signer(val policy: HostedPolicy, val signer: DecisionSigner)

    private val signing = Signing(bundles.rego, signingKey, SigningSettings(pure = pure, recordCalls = recordCalls))
    private val signers = ConcurrentHashMap<BundleName, Signer>()

    /**
     * The signed decision of [query] with [input] for [principal], with the bundle with the [name]. It holds the
     * [signedInput], if it is not null, and the values of the items of [include].
     */
    fun sign(name: BundleName, query: Query, input: Value, principal: Principal, signedInput: SignedInput?, include: Set<Inclusion>): SignedDecision {
        val policy = bundles.policy(name) ?: throw ApiError.noBundle(name)
        val signer = signers.compute(name) { _, signer ->
            if (signer?.policy === policy) signer else Signer(policy, signing.decision(policy.bundle, name))
        }!!
        return signer.signer.sign(query, input, policy.data, principal, signedInput, include)
    }
}
