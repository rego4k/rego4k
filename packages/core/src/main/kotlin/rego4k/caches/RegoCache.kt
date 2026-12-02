package rego4k.caches

import rego4k.compiler.compiled.CompiledPolicy
import java.time.InstantSource
import java.util.TreeMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import java.util.concurrent.FutureTask

/**
 * A cache of compiled policies. Give it to a `Rego`. Then `Rego.compile` compiles a set of modules only if the cache
 * does not have it. The key is a SHA-256 hash of the modules and of the options of the `Rego` that change the compiled
 * policy, and the builtins that the parser calls (see `Rego.compile` and [PolicyKey]). Many `Rego`s can share a cache.
 * Each `Rego` evaluates a cached policy with its own builtins.
 *
 * The cache has these limits:
 * - [maxBytes]: the maximum estimated size of all its policies. The estimate counts the nodes of the compiled rules
 *   (see [estimatedBytes]).
 * - [maxEntries]: the maximum number of policies.
 *
 * If a limit is exceeded, the cache evicts the policy with the earliest last use first. A use is an evaluation of a query
 * on the policy, or a compile that gives the policy. [clock] gives the time of a use. If two uses have the same time,
 * the earlier use is first. The cache keeps its policies in the order of their last use (a [TreeMap] of [Use]s), so an
 * eviction takes O(log n) time. Each use updates the order under the lock. An evicted policy continues to work. The
 * next compile of its modules compiles them again.
 *
 * Many threads can use the cache. If two threads compile the same modules at the same time, one thread compiles them,
 * and the other thread waits for its result. One lock guards the state of the cache, but no thread holds it while it
 * compiles. Thus a compile does not stop the compiles of other modules. If a compile fails, the cache does not keep
 * the error: each thread that waited gets the exception, and the next compile tries again.
 *
 * By default, a `Rego` has no cache. [global] is a cache for the whole JVM, if an application wants one.
 */
class RegoCache(
    private val maxBytes: Long = Long.MAX_VALUE,
    private val maxEntries: Int = Int.MAX_VALUE,
    private val clock: InstantSource = InstantSource.system(),
) {
    // The lock of this object guards all the fields below.
    private val compiled = HashMap<PolicyKey, CachedPolicy>()
    /** The keys of [compiled], by the last use of their policies. The first entry has the earliest last use. */
    private val byLastUse = TreeMap<Use, PolicyKey>()
    private var uses = 0L
    private val compiling = HashMap<PolicyKey, FutureTask<CachedPolicy>>()
    private var bytes = 0L
    private var hits = 0L
    private var misses = 0L
    private var evictions = 0L

    /** The statistics now. */
    val statistics: CacheStatistics
        get() = synchronized(this) { CacheStatistics(hits, misses, evictions, compiled.size, bytes) }

    /**
     * The policy of [key]. If the cache does not have it, this function calls [compile] one time for all the threads.
     */
    internal fun policy(key: PolicyKey, compile: () -> CompiledPolicy): CachedPolicy {
        val task: FutureTask<CachedPolicy>
        val isNew: Boolean
        synchronized(this) {
            compiled[key]?.let { policy ->
                hits++
                used(policy)
                return policy
            }
            isNew = key !in compiling
            if (isNew) misses++ else hits++
            task = compiling.getOrPut(key) { FutureTask { CachedPolicy(compile(), this) } }
        }
        if (isNew) {
            task.run()
            synchronized(this) {
                compiling.remove(key)
                if (task.state() == Future.State.SUCCESS) add(key, task.resultNow())
            }
        }
        return try {
            task.get()
        } catch (e: ExecutionException) {
            throw e.cause!!
        }
    }

    /**
     * Records a use of [policy] now. If the cache does not have the policy, this function does nothing: the cache
     * evicted it, or it did not add it yet.
     */
    internal fun used(policy: CachedPolicy) {
        synchronized(this) {
            val key = byLastUse.remove(policy.lastUse ?: return) ?: return
            use(policy, key)
        }
    }

    /** Sets the last use of [policy], the policy of [key], to now. The caller holds the lock. */
    private fun use(policy: CachedPolicy, key: PolicyKey) {
        val use = Use(clock.instant(), uses++)
        policy.lastUse = use
        byLastUse[use] = key
    }

    /** Adds [policy], and evicts the policies with the earliest last use until no limit is exceeded. */
    private fun add(key: PolicyKey, policy: CachedPolicy) {
        compiled[key] = policy
        use(policy, key)
        bytes += policy.bytes
        while (compiled.size > maxEntries || bytes > maxBytes) {
            val evicted = compiled.remove(byLastUse.pollFirstEntry().value)!!
            bytes -= evicted.bytes
            evictions++
        }
    }

    companion object {
        /**
         * A cache for the whole JVM. It is opt-in: no `Rego` uses it unless you give it. Its limit is 256 MiB of estimated
         * size, and it takes the time from the system clock.
         */
        val global = RegoCache(maxBytes = 256L * 1024 * 1024)
    }
}
