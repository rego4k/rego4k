package rego4k.server.bundles

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.bundles.hashing.RevisionHashTreatment
import rego4k.bundles.hashing.hash
import rego4k.decisions.bundles.BundleName
import rego4k.evaluator.QueryResult
import rego4k.values.Value

/**
 * The policy and the [data] of the [bundle] that a [HostedBundles] hosts under the [name]. [rego] compiles the policy
 * and reads the data one time. A reload of the bundle makes a new `HostedPolicy`, so a module can keep the values that
 * it computes from one policy, for example a signer, as long as `HostedBundles` gives the same policy.
 */
class HostedPolicy internal constructor(val name: BundleName, val bundle: Bundle, rego: Rego) {
    private val policy = bundle.compile(rego)

    /** The data of the bundle. */
    val data: Value = bundle.data(rego)

    /** The revision in the manifest of the bundle, or null if it has none. */
    val revision: String? = bundle.manifest?.revision

    /** The hash of the bundle, with the revision, in hexadecimal: the policy of a signed decision (see `Bundle.hash`). */
    val hash: String = bundle.hash(RevisionHashTreatment.INCLUDED).hex

    /**
     * The result of the Rego [query] with [input]: the solutions, and the provided values that the query read. A null
     * input is undefined, as in OPA for a request with no input.
     */
    fun result(query: String, input: Value?): QueryResult = policy.prepare(query).result(input, data)
}
