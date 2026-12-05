package rego4k.server.signing.inputs

import java.time.Instant

/**
 * The ids of the signed inputs that a server accepted. The server refuses a signed input whose id it has, because the
 * signed input came again (a replay). The server keeps an id until its signed input expires. After that time, the
 * server refuses the signed input for its timestamp.
 *
 * The default store ([invoke]) is in the memory of one process. Thus the protection is best effort: a different server
 * process, or a restart, does not know the ids. A deployment with many servers gives all of them one shared store with
 * this interface, for example a Redis `SET id 1 NX PXAT expires`.
 */
fun interface SeenIds {
    /**
     * Adds [id], and keeps it until [expires]. Gives true if the store did not have the id, and false if it had it.
     * [now] is the time of the server, so that the store can delete the ids that expired.
     */
    fun add(id: String, expires: Instant, now: Instant): Boolean

    companion object {
        /**
         * The ids in the memory of this process, at most [maxIds]. If the store is full, it deletes the id that expires
         * first. Then a replay of that signed input is possible until it expires. Give a [maxIds] larger than the number
         * of signed inputs that the server accepts in two windows of time.
         */
        @JvmStatic
        @JvmOverloads
        @JvmName("create")
        operator fun invoke(maxIds: Int = 100_000): SeenIds = RecentIds(maxIds)
    }
}
