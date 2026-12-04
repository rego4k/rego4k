package rego4k.server.bundles

import rego4k.partial.PartialOptions
import rego4k.partial.PartialResult
import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.bundles.hashing.RevisionHashTreatment
import rego4k.bundles.hashing.hash
import rego4k.signing.verifier.bundles.BundleName
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/**
 * The policy and the [data] of the [bundle] that a [HostedBundles] hosts under the [name]. [rego] compiles the policy
 * and reads the data one time. A reload of the bundle makes a new `HostedPolicy`, so a module can keep the values that
 * it computes from one policy, for example a signer, as long as `HostedBundles` gives the same policy.
 */
class HostedPolicy @Rego4kVolatile constructor(val name: BundleName, val bundle: Bundle, rego: Rego) {
    private val policy = bundle.compile(rego)

    /** The data of the bundle. */
    val data: Value = bundle.data(rego)

    /** The revision in the manifest of the bundle, or null if it has none. */
    val revision: String? = bundle.manifest?.revision

    /** The hash of the bundle, with the revision, in hexadecimal: the policy of a signed decision (see `Bundle.hash`). */
    val hash: String = bundle.hash(RevisionHashTreatment.INCLUDED).hex

    /**
     * The Rego [query], parsed and compiled on the policy, for an evaluation with [data]. A null input of the evaluation
     * is undefined, as in OPA for a request with no input.
     */
    fun prepare(query: String): Rego.Policy.Prepared = policy.prepare(query)

    /**
     * The partial evaluation of the Rego [query] with [input] and the data of the bundle, with the documents at the
     * [unknowns] unknown (see `Rego.Policy.partial`).
     */
    fun partial(query: String, input: Value?, unknowns: List<String>, options: PartialOptions): PartialResult =
        policy.partial(query, input, data, unknowns, options)
}
