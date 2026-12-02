package rego4k.server.bundles

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.decisions.bundles.BundleName

/**
 * The named bundles that a server hosts. [default] reads the default bundle, with the name [DEFAULT], and [others] read
 * the other bundles, each under its name. It reads each bundle one time now, and again at each [reload] of its
 * name. [rego] compiles all the bundles, and has the builtins and the `InstantSource` of the timestamps. Give it a
 * `RegoCache`, so that a bundle that did not change compiles only one time. The modules of a server use the same
 * bundles and the same [rego].
 */
class HostedBundles(val rego: Rego, default: () -> Bundle, others: Map<BundleName, () -> Bundle> = emptyMap()) {
    init {
        require(DEFAULT !in others) { "the name $DEFAULT is the name of the default bundle" }
    }

    private val hosted = (mapOf(DEFAULT to default) + others).mapValues { (name, read) -> HostedBundle(name, read, rego) }

    /** The policy of each bundle that it read last: [DEFAULT] first, then the other bundles in the order of the map. */
    val policies: List<HostedPolicy> get() = hosted.values.map { it.policy }

    /** The policy of the bundle with the [name] that it read last, or null if it has no such bundle. */
    fun policy(name: BundleName): HostedPolicy? = hosted[name]?.policy

    /**
     * Reads the bundle with the [name] again and hosts its policy. If the bundle cannot be read or compiled, this
     * function throws the error, and the bundle keeps the policy that it has. The other bundles do not change.
     */
    fun reload(name: BundleName = DEFAULT) {
        (hosted[name] ?: throw IllegalArgumentException("the server has no bundle $name")).reload()
    }

    companion object {
        /** The name of the default bundle: the bundle at the paths of OPA's API, for example `/v1/data`. */
        val DEFAULT = BundleName("default")
    }
}
