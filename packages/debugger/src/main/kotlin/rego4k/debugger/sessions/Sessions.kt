package rego4k.debugger.sessions

import java.time.Duration
import java.util.UUID

/**
 * The [Session]s of the debugger, one for each tab of a browser, by their ids. It holds a maximum of [limit] sessions.
 * A new session stops and removes the session that had no request for the longest time, if the limit is reached. It
 * also stops and removes each session that had no request for the time [idle].
 *
 * ```
 * val sessions = Sessions(limit = 8, idle = Duration.ofMinutes(30))
 * val id = sessions.add(session)
 * sessions[id]?.send(Command.STEP_INTO)
 * ```
 */
class Sessions(private val limit: Int, private val idle: Duration) {
    private class Entry(val session: Session, var used: Long)

    /** The sessions in the order of their last request, the oldest first: a get moves a session to the end. */
    private val entries = LinkedHashMap<String, Entry>(16, 0.75f, true)

    /** Adds [session] with a new id, and returns the id. */
    @Synchronized
    fun add(session: Session): String {
        removeIdle()
        while (entries.size >= limit) remove(entries.keys.first())
        val id = UUID.randomUUID().toString()
        entries[id] = Entry(session, System.nanoTime())
        return id
    }

    /** The session with the [id], or null if there is none: it was removed, or the id is not correct. */
    @Synchronized
    operator fun get(id: String): Session? {
        removeIdle()
        return entries[id]?.also { it.used = System.nanoTime() }?.session
    }

    private fun remove(id: String) {
        entries.remove(id)?.session?.stop()
    }

    private fun removeIdle() {
        val now = System.nanoTime()
        entries.filterValues { now - it.used >= idle.toNanos() }.keys.forEach(::remove)
    }
}
