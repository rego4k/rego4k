package rego4k.server.shaking

import org.http4k.core.Filter
import org.http4k.core.NoOp
import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.caches.RegoCache
import rego4k.server.DecisionServer
import rego4k.server.bundles.HostedBundles
import rego4k.signing.verifier.bundles.BundleName
import rego4k.stdlib.stdlib
import rego4k.re2.Re2Engine

/** The server of the tests: the module `shaking` with the example of "Tree shaking" in the README of `rego4k-bundles-core`. */
object ShakingServers {
    /** A shared library, of which the decision `authz/allow` uses one rule, and a data file with more data than it reads. */
    val files = mapOf(
        "authz/policy.rego" to "package authz\n\nimport data.lib.roles\nimport data.lib.time\n\ndefault allow := false\n\n" +
            "allow if roles.is_admin(input.user)\n\ndeny if time.weekend\n",
        "lib/roles.rego" to "package lib.roles\n\n# Admins can do anything.\nis_admin(user) if user in data.roles.admins\n\n" +
            "# Auditors can read.\ncan_audit(user) if user in data.roles.auditors\n",
        "lib/time.rego" to "package lib.time\n\nweekend if time.weekday(time.now_ns()) in {\"Saturday\", \"Sunday\"}\n",
        "roles/data.json" to """{"admins": ["alice"], "auditors": ["bob"]}""" + "\n",
    )

    /**
     * The bundles: the default bundle has the [files], and the bundle `billing` has the policy of the example of the
     * README, with the example entrypoint `billing/audit` in its manifest.
     */
    fun bundles() = HostedBundles(
        Rego(Builtins.Pure.stdlib(Re2Engine), cache = RegoCache()),
        { Bundle.of(files.map { (path, text) -> path to text.toByteArray() }) },
        mapOf(
            BundleName("billing") to {
                Bundle.of(
                    listOf(
                        "billing/policy.rego" to "package billing\n\nallow if input.amount < 100\n\naudit if input.amount > 1000\n".toByteArray(),
                        ".manifest" to """{"metadata": {"entrypoints": ["billing/audit"]}}""".toByteArray(),
                    ),
                )
            },
        ),
    )

    /** The server with only the module `shaking`, with the tree shaking page below `/shaking`. */
    fun server() = DecisionServer(Filter.NoOp, listOf(TreeShaking.module(bundles())))
}
