package rego4k.caches.lru

import java.time.Instant
import rego4k.optins.Rego4kVolatile

/**
 * A use of a policy in an [LruCache]: the [time] of the use, and the [number] of the use in the cache. The cache gives
 * each use the next number, so two uses are never equal. A use is before another use if its time is earlier. If the
 * times are the same, the use with the lower number is first.
 */
@Rego4kVolatile class Use(private val time: Instant, private val number: Long) : Comparable<Use> {
    override fun compareTo(other: Use): Int {
        val byTime = time.compareTo(other.time)
        return if (byTime != 0) byTime else number.compareTo(other.number)
    }
}
