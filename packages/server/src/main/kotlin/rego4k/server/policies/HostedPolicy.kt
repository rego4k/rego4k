package rego4k.server.policies

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.bundles.hashing.RevisionHashTreatment
import rego4k.bundles.hashing.hash
import rego4k.decisions.bundles.BundleName
import rego4k.decisions.Principal
import rego4k.decisions.Query
import rego4k.decisions.signing.DecisionSigner
import rego4k.decisions.signing.SignedDecision
import rego4k.decisions.signing.SigningKey
import rego4k.values.Value

/**
 * The policy and the data of the [bundle] that a server hosts under the [name]. [rego] compiles the policy and reads the
 * data one time. The signer signs with [signingKey], and names the bundle in each decision. If [pure] is true, it does
 * not sign a decision of a query that called an impure builtin.
 */
internal class HostedPolicy(val bundle: Bundle, rego: Rego, signingKey: SigningKey, pure: Boolean, name: BundleName) {
    private val policy = bundle.compile(rego)
    private val data = bundle.data(rego)
    private val signer = DecisionSigner(bundle, rego, signingKey, pure, name)

    /** The revision in the manifest of the bundle, or null if it has none. */
    val revision: String? = bundle.manifest?.revision

    /** The hash of the bundle, with the revision, in hexadecimal: the policy of a signed decision (see `Bundle.hash`). */
    val hash: String = bundle.hash(RevisionHashTreatment.INCLUDED).hex

    /** The solutions of the Rego [query] with [input]. A null input is undefined, as in OPA for a request with no input. */
    fun solutions(query: String, input: Value?): List<Map<String, Value>> = policy.prepare(query).eval(input, data)

    /** The output of [query] with [input] (see [Query.output]). Null if the output is undefined. */
    fun output(query: Query, input: Value?): Value? = query.output(solutions(query.source, input))

    /** The signed decision of [query] with [input] for [principal]. */
    fun sign(query: Query, input: Value, principal: Principal): SignedDecision = signer.sign(query, input, data, principal)
}
