package rego4k.caches.lru

import rego4k.caches.CachedPolicy
import rego4k.caches.PolicyKey
import rego4k.caches.RegoCache
import rego4k.compiler.compiled.CompiledPolicy
import java.time.InstantSource
import java.util.TreeMap
import java.util.concurrent.ExecutionException
import java.util.concurrent.Future
import java.util.concurrent.FutureTask

/**
 * A [RegoCache] that evicts the policy with the earliest last use (least recently used). `RegoCache(...)` gives it.
 *
 * The cache has these limits:
 * - [maxBytes]: the maximum estimated size of all its policies. The estimate counts the nodes of the compiled rules
 *   (see [estimatedBytes]).
 * - [maxEntries]: the maximum number of policies.
 *
 * If a limit is exceeded, the cache evicts the policy with the earliest last use first. A use is an evaluation of a query
 * on the policy (see [CachedPolicy.used]), or a compile that gives the policy. [clock] gives the time of a use. If two
 * uses have the same time, the earlier use is first. The cache keeps its policies in the order of their last use (a
 * [TreeMap] of [Use]s), so an eviction takes O(log n) time. Each use updates the order under the lock. An evicted policy
 * continues to work. The next compile of its modules compiles them again.
 *
 * Many threads can use the cache. If two threads compile the same modules at the same time, one thread compiles them,
 * and the other thread waits for its result. One lock guards the state of the cache, but no thread holds it while it
 * compiles. Thus a compile does not stop the compiles of other modules. If a compile fails, the cache does not keep
 * the error: each thread that waited gets the exception, and the next compile tries again.
 */
class LruCache(
    private val maxBytes: Long,
    private val maxEntries: Int,
    private val clock: InstantSource,
) : RegoCache {
    /** A policy in the cache, with its [key], its estimated size and its last use. The lock of the cache guards [lastUse]. */
    private inner class Entry(val key: PolicyKey, compiled: CompiledPolicy) {
        val policy = CachedPolicy(compiled) { used(this) }
        val bytes = compiled.estimatedBytes()
        var lastUse: Use? = null
    }

    // The lock of this object guards all the fields below.
    private val entries = HashMap<PolicyKey, Entry>()
    /** The entries, by their last use. The first entry has the earliest last use. */
    private val byLastUse = TreeMap<Use, Entry>()
    private var uses = 0L
    private val compiling = HashMap<PolicyKey, FutureTask<Entry>>()
    private var bytes = 0L
    private var hits = 0L
    private var misses = 0L
    private var evictions = 0L

    /** The statistics now. */
    val statistics: CacheStatistics
        get() = synchronized(this) { CacheStatistics(hits, misses, evictions, entries.size, bytes) }

    override fun policy(key: () -> PolicyKey, compile: () -> CompiledPolicy): CachedPolicy {
        val policyKey = key()
        val task: FutureTask<Entry>
        val isNew: Boolean
        synchronized(this) {
            entries[policyKey]?.let { entry ->
                hits++
                use(entry)
                return entry.policy
            }
            isNew = policyKey !in compiling
            if (isNew) misses++ else hits++
            task = compiling.getOrPut(policyKey) { FutureTask { Entry(policyKey, compile()) } }
        }
        if (isNew) {
            task.run()
            synchronized(this) {
                compiling.remove(policyKey)
                if (task.state() == Future.State.SUCCESS) add(task.resultNow())
            }
        }
        return try {
            task.get().policy
        } catch (e: ExecutionException) {
            throw e.cause!!
        }
    }

    /**
     * Records a use of the policy of [entry] now. If the cache does not have the entry, this function does nothing: the
     * cache evicted it, or it did not add it yet.
     */
    private fun used(entry: Entry) {
        synchronized(this) {
            if (entries[entry.key] === entry) use(entry)
        }
    }

    /** Sets the last use of [entry] to now. The caller holds the lock, and [entry] is in the cache. */
    private fun use(entry: Entry) {
        entry.lastUse?.let(byLastUse::remove)
        val use = Use(clock.instant(), uses++)
        entry.lastUse = use
        byLastUse[use] = entry
    }

    /** Adds [entry], and evicts the entries with the earliest last use until no limit is exceeded. */
    private fun add(entry: Entry) {
        entries[entry.key] = entry
        use(entry)
        bytes += entry.bytes
        while (entries.size > maxEntries || bytes > maxBytes) {
            val evicted = byLastUse.pollFirstEntry().value
            entries.remove(evicted.key)
            bytes -= evicted.bytes
            evictions++
        }
    }
}
