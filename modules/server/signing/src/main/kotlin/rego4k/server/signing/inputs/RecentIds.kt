package rego4k.server.signing.inputs

import java.time.Instant
import java.util.PriorityQueue

/**
 * The [SeenIds] in the memory of this process, at most [maxIds]. A queue holds the ids in the order of their expiry.
 * Thus an addition deletes the ids that expired, and the id that expires first if the store is full, in O(log n) time.
 */
internal class RecentIds(private val maxIds: Int) : SeenIds {
    private class Seen(val id: String, val expires: Instant)

    private val ids = HashSet<String>()
    private val byExpiry = PriorityQueue<Seen>(compareBy { it.expires })

    init {
        require(maxIds > 0) { "maxIds must be positive, but it is $maxIds" }
    }

    @Synchronized
    override fun add(id: String, expires: Instant, now: Instant): Boolean {
        while (byExpiry.peek()?.let { it.expires <= now } == true) ids.remove(byExpiry.poll().id)
        if (id in ids) return false
        if (ids.size >= maxIds) ids.remove(byExpiry.poll().id)
        ids.add(id)
        byExpiry.add(Seen(id, expires))
        return true
    }
}
