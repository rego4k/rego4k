package rego4k.server.bundles

import rego4k.Rego
import rego4k.bundles.Bundle
import rego4k.signing.verifier.bundles.BundleName
import java.time.Duration
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.function.BiConsumer

/**
 * The named bundles that a server hosts. [default] reads the default bundle, with the name [DEFAULT], and [others] read
 * the other bundles, each under its name. It reads each bundle one time now, and again at each [reload] of its
 * name. [rego] compiles all the bundles, and has the builtins and the clock (an `InstantSource`). Give it a
 * `RegoCache`, so that a bundle that did not change compiles only one time. The modules of a server use the same
 * bundles and the same [rego].
 */
class HostedBundles @JvmOverloads constructor(val rego: Rego, default: () -> Bundle, others: Map<BundleName, () -> Bundle> = emptyMap()) {
    init {
        require(DEFAULT !in others) { "the name $DEFAULT is the name of the default bundle" }
    }

    /** The hosted bundles. [host] replaces the map with a copy that has one more bundle, so a reader never sees a change. */
    @Volatile
    private var hosted = (mapOf(DEFAULT to default) + others).mapValues { (name, read) -> HostedBundle(name, read, rego) }

    /** The policy of each bundle that it read last: [DEFAULT] first, then the other bundles in the order of the map. */
    val policies: List<HostedPolicy> get() = hosted.values.map { it.policy }

    /** The policy of the bundle with the [name] that it read last, or null if it has no such bundle. */
    fun policy(name: BundleName): HostedPolicy? = hosted[name]?.policy

    /**
     * Reads a new bundle with [read], and hosts it under the [name], after the other bundles. If the bundle cannot be
     * read or compiled, this function throws the error, and the server does not host it. If the server already has a
     * bundle with the [name], this function throws an [IllegalArgumentException]. [reloadEvery] does not reload a bundle
     * that this function hosts after it.
     */
    @Synchronized
    fun host(name: BundleName, read: () -> Bundle) {
        require(name !in hosted) { "the server already has a bundle $name" }
        hosted = hosted + (name to HostedBundle(name, read, rego))
    }

    /**
     * Reads the bundle with the [name] again and hosts its policy. If the bundle cannot be read or compiled, this
     * function throws the error, and the bundle keeps the policy that it has. The other bundles do not change.
     */
    @JvmOverloads
    fun reload(name: BundleName = DEFAULT) {
        (hosted[name] ?: throw IllegalArgumentException("the server has no bundle $name")).reload()
    }

    /**
     * Reloads each bundle again and again, each [period], on the [scheduler], until the scheduler shuts down. Each bundle
     * reloads on its own. If a bundle cannot be read or compiled, it keeps its policy, and [failed] gets its name and the
     * error. The application gives the scheduler, and shuts it down.
     */
    fun reloadEvery(period: Duration, scheduler: ScheduledExecutorService, failed: (BundleName, Exception) -> Unit) {
        for (name in hosted.keys) {
            scheduler.scheduleWithFixedDelay(
                {
                    try {
                        reload(name)
                    } catch (e: Exception) {
                        failed(name, e)
                    }
                },
                period.toNanos(), period.toNanos(), TimeUnit.NANOSECONDS,
            )
        }
    }

    /** Reloads each bundle on [period] with a Java [BiConsumer] error handler. */
    fun reloadEvery(period: Duration, scheduler: ScheduledExecutorService, failed: BiConsumer<BundleName, Exception>) =
        reloadEvery(period, scheduler) { name, error -> failed.accept(name, error) }

    companion object {
        /** The name of the default bundle: the bundle at the paths of OPA's API, for example `/v1/data`. */
        @JvmField
        val DEFAULT = BundleName("default")
    }
}
