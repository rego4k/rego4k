package rego4k.debugger.sessions

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import rego4k.Rego
import rego4k.RegoFile
import rego4k.RegoFileName
import rego4k.builtins.Builtins
import rego4k.debugger.recordings.Status
import rego4k.stdlib.stdlib
import rego4k.values.Obj
import java.time.Duration

/** The sessions of the tabs of a browser: the limit, and the stop of a session that had no request for a time. */
class SessionsTest {
    private val query = Rego(Builtins.stdlib).compile(mapOf(RegoFileName("p.rego") to RegoFile("package p\n\nx := 1\n"))).prepare("data.p.x")

    private fun started() = Session(query, null, Obj.EMPTY, emptySet()).also { it.start() }

    @Test
    fun `a new session stops the session that had no request for the longest time, at the limit`() {
        val sessions = Sessions(limit = 2, idle = Duration.ofHours(1))
        val first = started()
        val second = started()
        val a = sessions.add(first)
        val b = sessions.add(second)
        sessions[a]
        sessions.add(started())
        assertNotNull(sessions[a])
        assertNull(sessions[b])
        assertEquals(Status.STOPPED, second.send(Command.STEP_INTO).status)
        assertEquals(Status.PAUSED, first.send(Command.STEP_INTO).status)
    }

    @Test
    fun `a session that had no request for the idle time stops`() {
        val sessions = Sessions(limit = 2, idle = Duration.ZERO)
        val session = started()
        val id = sessions.add(session)
        assertNull(sessions[id])
        assertEquals(Status.STOPPED, session.send(Command.STEP_INTO).status)
    }
}
