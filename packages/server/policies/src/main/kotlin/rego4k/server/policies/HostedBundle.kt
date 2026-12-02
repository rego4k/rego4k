package rego4k.server.policies

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.decisions.bundles.BundleName
import rego4k.decisions.signing.SigningKey

/**
 * A bundle that a server hosts under its [name]. [read] reads the bundle: one time now, and again at each [reload].
 * Each bundle reloads on its own. [rego], [signingKey] and [pure] are as in [HostedPolicy].
 */
internal class HostedBundle(
    val name: BundleName,
    private val read: () -> Bundle,
    private val rego: Rego,
    private val signingKey: SigningKey,
    private val pure: Boolean,
) {
    /** The policy of the bundle that the server read last. */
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

    private fun host() = HostedPolicy(read(), rego, signingKey, pure, name)
}
