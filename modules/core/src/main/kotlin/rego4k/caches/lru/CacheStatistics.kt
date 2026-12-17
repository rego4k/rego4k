package rego4k.caches.lru

/**
 * The statistics of an [LruCache], for an application to monitor.
 * - [hits]: the compiles that got a policy from the cache, also a policy that another thread was compiling.
 * - [misses]: the compiles that compiled the modules.
 * - [evictions]: the policies that the cache removed because of a limit.
 * - [entries]: the policies in the cache now.
 * - [bytes]: the estimated size of the policies in the cache now.
 */
data class CacheStatistics(
    val hits: Long,
    val misses: Long,
    val evictions: Long,
    val entries: Int,
    val bytes: Long
)
