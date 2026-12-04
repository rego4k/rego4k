package rego4k.demo.bundles

import rego4k.Rego
import rego4k.builtins.Builtins
import rego4k.bundles.Bundle
import rego4k.budgets.Budget
import rego4k.demo.directories.BundleDirectory
import rego4k.demo.directories.DemoDirectory
import rego4k.demo.directories.DirectoryException
import rego4k.demo.files.DemoFiles
import rego4k.demo.limits.DemoLimits
import rego4k.errors.RegoException
import rego4k.httpsend.httpSend
import rego4k.server.bundles.HostedBundles
import rego4k.signing.verifier.bundles.BundleName
import rego4k.re2.Re2Engine
import rego4k.full.stdlib

/**
 * The bundles of the demo: the built-in bundles, or the bundles of a directory of the user. The built-in bundles are in
 * the directory `bundles/` next to this file, in the layout of a [DemoDirectory]:
 * - `default`: RBAC for an HTTP API. It is the default bundle, so it also has the paths of OPA's API, for example
 *   `POST /v1/data/httpapi/authz/decision`.
 * - `kubernetes`: a validating admission webhook for pods.
 * - `documents`: a policy that filters the documents that a user can read.
 * - `change-windows`: a policy that reads the time with `time.now_ns`, a provided builtin.
 * - `expenses`: a policy that calls `http.send`. The [StaffDirectory] answers in memory.
 * - `orders`: a policy that uses a few rules of a shared library. Tree shaking removes the other rules.
 * - `platform`: four decisions of a company platform with shared libraries. The tree shaking page opens on it, with
 *   two of its decisions (see [firstToShake] and [firstEntrypoints]).
 */
object DemoBundles {
    /** The built-in bundles. The pages cannot change them. */
    val BUILT_IN: DemoDirectory get() = DemoDirectory(DemoFiles.directory.toPath(), writable = false)

    /**
     * The bundles of the [directory], with OPA's builtins and an `http.send` that sends each request to the
     * [StaffDirectory]. One `Rego` with a `RegoCache` compiles the bundles and the modules of the debugger. Each
     * evaluation has the [budget], and the cache keeps at most [DemoLimits.cache] policies. The bundle
     * `default` is the default bundle. If the directory has no bundle `default`, the default bundle is empty. If a
     * bundle cannot be read or compiled, this function throws a [DirectoryException] that names its directory.
     */
    fun hosted(directory: DemoDirectory, budget: Budget): HostedBundles {
        val rego = Rego(Builtins.stdlib(Re2Engine) + Builtins.httpSend(StaffDirectory), cache = DemoLimits.cache(), budget = budget)
        val all = directory.bundles()
        val (defaults, others) = all.partition { BundleName(it.name) == HostedBundles.DEFAULT }
        val hosted = named(defaults) { HostedBundles(rego, { directory.bundle(HostedBundles.DEFAULT.value)?.bundle() ?: Bundle() }) }
        for (bundle in others) named(listOf(bundle)) { hosted.host(BundleName(bundle.name), bundle::bundle) }
        return hosted
    }

    /** The bundle of the built-in bundles that shows tree shaking best: each decision uses only a part of the bundle. */
    val PLATFORM = BundleName("platform")

    /**
     * The bundle that the tree shaking page shows first: [PLATFORM] if the [bundles] have it, or else the default bundle.
     * The default bundle of the built-in bundles is one policy, and tree shaking deletes nothing from it.
     */
    fun firstToShake(bundles: HostedBundles): BundleName = PLATFORM.takeIf { bundles.policy(it) != null } ?: HostedBundles.DEFAULT

    /**
     * The entrypoints that the tree shaking page shakes first: two decisions of [PLATFORM], if the page shows it first.
     * The two decisions share `has_role` of `lib/roles`. Only the API keeps `lib/text` and `lib/audit`, and only the
     * deployments keep `lib/calendar`. Thus the page shows why a rule stays. For another bundle, the list is empty, and
     * the page shakes the default entrypoint of the bundle.
     */
    fun firstEntrypoints(bundles: HostedBundles): List<String> =
        if (firstToShake(bundles) == PLATFORM) listOf("api/authz/decision", "deployments/approval/decision") else emptyList()

    /** The result of [host], with the path of the bundle in the message of an error of the compiler. */
    private fun <T> named(bundles: List<BundleDirectory>, host: () -> T): T = try {
        host()
    } catch (e: RegoException) {
        throw DirectoryException("${bundles.joinToString { it.path.toString() }}: ${e.message}")
    }
}
