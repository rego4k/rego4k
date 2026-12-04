package rego4k.signing.signer

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.signing.verifier.Principal
import rego4k.signing.verifier.Query
import rego4k.signing.verifier.Sha256
import rego4k.signing.verifier.bundles.BundleName
import rego4k.signing.verifier.errors.DecisionException
import rego4k.signing.verifier.inputs.SignedInput
import rego4k.values.Value

/**
 * Evaluates queries of the policy in [bundle], and signs each decision with [signingKey]. The signed decision is a DSSE
 * envelope that holds an in-toto Statement v1 (see `Decision`). Its signature has the key ID and the certificate chain
 * of the signing key.
 * [rego] compiles the bundle one time, and gives the provided values of each query: the time from its `InstantSource`,
 * its local zone and its runtime. The decision records the provided values that the query read.
 *
 * If [pure] is true, the signer does not sign a decision whose query called an impure builtin. It throws a
 * [DecisionException]. A `Rego` with `pure = true` has no impure builtins, so its queries never call one.
 * If [bundleName] is not null, each decision names the bundle, for example in a server that hosts more than one bundle.
 *
 * ```
 * val key = SigningKey("decisions-2026", Key(File("private_key.pem").readText(), SignatureAlgorithm.ES256), File("chain.pem").readText())
 * val signer = DecisionSigner(bundle, Rego.standard(Re2Engine), key)
 * val signed = signer.sign(Query.Entrypoint("authz/allow"), input, bundle.data(rego), Principal("https://login.example.com", "billing"))
 * if (signed.decision.output == Bool.TRUE) audit.write(signed.envelope)
 * ```
 */
class DecisionSigner(
    bundle: Bundle,
    private val rego: Rego,
    private val signingKey: SigningKey,
    private val pure: Boolean = false,
    private val bundleName: BundleName? = null,
) {
    private val compiled = bundle.compile(rego)
    private val policy = bundle.policyHash()

    /**
     * Evaluates [query] with [input] and [data] at the time of [rego], and signs the decision. The decision names
     * the [principal] that sent the input, or no principal if it is null. It holds the [signedInput], if it is not null.
     * The caller verifies the signed input first (see `SignedInput.verify`). If the signed input is not for [input] and
     * [query], this function throws a [DecisionException].
     */
    @JvmOverloads
    fun sign(query: Query, input: Value, data: Value, principal: Principal?, signedInput: SignedInput? = null): SignedDecision {
        signedInput?.checkFor(Sha256.of(input), query)
        val decision = compiled.decide(policy, bundleName, query, input, data, principal, rego.clock.instant(), rego.localZone, rego.runtime)
            .copy(signedInput = signedInput)
        if (pure && decision.calledImpureBuiltin) {
            throw DecisionException("the query called an impure builtin, and a pure signer does not sign its decision")
        }
        return SignedDecision(decision, signingKey.sign(decision.statement()))
    }
}
