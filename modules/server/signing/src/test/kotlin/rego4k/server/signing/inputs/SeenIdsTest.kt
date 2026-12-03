package rego4k.server.signing.inputs

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.time.Instant

/** The ids in the memory of one process: a replay, an id that expired, and a full store. */
class SeenIdsTest {
    private val now = Instant.parse("2026-12-01T10:00:00Z")

    @Test
    fun `the store refuses an id that it has, until the id expires`() {
        val ids = SeenIds()
        assertEquals(true, ids.add("a", now.plusSeconds(300), now))
        assertEquals(false, ids.add("a", now.plusSeconds(300), now.plusSeconds(299)))
        assertEquals(true, ids.add("a", now.plusSeconds(900), now.plusSeconds(300)))
    }

    @Test
    fun `a full store deletes the id that expires first`() {
        val ids = SeenIds(maxIds = 2)
        assertEquals(true, ids.add("late", now.plusSeconds(600), now))
        assertEquals(true, ids.add("early", now.plusSeconds(60), now))
        assertEquals(true, ids.add("new", now.plusSeconds(300), now))
        assertEquals(true, ids.add("early", now.plusSeconds(60), now))
        assertEquals(false, ids.add("late", now.plusSeconds(600), now))
    }
}
