package rego4k.caches

import rego4k.caches.lru.LruCache
import rego4k.compiler.compiled.CompiledPolicy
import java.time.InstantSource

/**
 * A cache of compiled policies. Give it to a `Rego`. Then `Rego.compile` compiles a set of modules only if the cache
 * does not have it. The key holds a SHA-256 hash of the modules, and the parser and the compiler of the `Rego` (see
 * [PolicyKey]). Many `Rego`s can share a cache. Each `Rego` evaluates a cached policy with its own builtins.
 *
 * `RegoCache(maxBytes, maxEntries, clock)` gives a cache that evicts the policy with the earliest last use (see
 * [LruCache]). [NONE] keeps nothing: each compile compiles the modules again. By default, a `Rego` has [NONE].
 * [global] is a cache for the whole JVM, if an application wants one.
 */
interface RegoCache {
    /**
     * The policy of the [key]. If the cache does not have it, this function calls [compile]. A cache calls [key] only if
     * it keeps policies, because the hash of the modules takes time.
     */
    fun policy(key: () -> PolicyKey, compile: () -> CompiledPolicy): CachedPolicy

    companion object {
        /** A cache with the limits [maxBytes] and [maxEntries]. [clock] gives the time of each use. See [LruCache]. */
        @JvmStatic
        @JvmOverloads
        @JvmName("create")
        operator fun invoke(
            maxBytes: Long = Long.MAX_VALUE,
            maxEntries: Int = Int.MAX_VALUE,
            clock: InstantSource = InstantSource.system(),
        ): LruCache = LruCache(maxBytes, maxEntries, clock)

        /** The cache that keeps nothing. Each compile compiles the modules again. */
        @JvmField
        val NONE: RegoCache = object : RegoCache {
            override fun policy(key: () -> PolicyKey, compile: () -> CompiledPolicy) = CachedPolicy(compile())
        }

        /**
         * A cache for the whole JVM. It is opt-in: no `Rego` uses it unless you give it. Its limit is 256 MiB of estimated
         * size, and it takes the time from the system clock.
         */
        @JvmField
        val global = RegoCache(maxBytes = 256L * 1024 * 1024)
    }
}
