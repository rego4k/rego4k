package rego4k.server.bundles

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.signing.verifier.bundles.BundleName
import rego4k.optins.Rego4kVolatile

/**
 * A bundle that a [HostedBundles] hosts under its [name]. [read] reads the bundle: one time now, and again at each
 * [reload]. Each bundle reloads on its own. [rego] compiles the policy.
 */
@Rego4kVolatile class HostedBundle(val name: BundleName, private val read: () -> Bundle, private val rego: Rego) {
    /** The policy of the bundle that the bundles read last. */
    @Volatile
    var policy = host()
        private set

    /**
     * Reads the bundle again and hosts its policy. If the bundle cannot be read or compiled, this function throws the
     * error, and the bundle keeps the policy that it has.
     */
    fun reload() {
        policy = host()
    }

    private fun host() = HostedPolicy(name, read(), rego)
}
