package rego4k.server.policies

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.decisions.Principal
import rego4k.decisions.Query
import rego4k.decisions.signing.DecisionSigner
import rego4k.decisions.signing.SignedDecision
import rego4k.decisions.signing.SigningKey
import rego4k.values.Value

/**
 * The policy and the data of the [bundle] that a server hosts. [rego] compiles the policy and reads the data one time.
 * The signer signs with [signingKey]. If [pure] is true, it does not sign a decision of a query that called an impure builtin.
 */
internal class HostedPolicy(bundle: Bundle, rego: Rego, signingKey: SigningKey, pure: Boolean) {
    private val policy = bundle.compile(rego)
    private val data = bundle.data(rego)
    private val signer = DecisionSigner(bundle, rego, signingKey, pure)

    /** The solutions of the Rego [query] with [input]. A null input is undefined, as in OPA for a request with no input. */
    fun solutions(query: String, input: Value?): List<Map<String, Value>> = policy.prepare(query).eval(input, data)

    /** The output of [query] with [input] (see [Query.output]). Null if the output is undefined. */
    fun output(query: Query, input: Value?): Value? = query.output(solutions(query.source, input))

    /** The signed decision of [query] with [input] for [principal]. */
    fun sign(query: Query, input: Value, principal: Principal): SignedDecision = signer.sign(query, input, data, principal)
}
