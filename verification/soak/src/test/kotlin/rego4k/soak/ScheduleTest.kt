package rego4k.soak

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ScheduleTest {
    private val schedule = Schedule(48.0)

    @Test
    fun `the fuzzing runs first, for a quarter of the time`() {
        assertEquals(12 * 3600.0, schedule.fuzzSeconds)
        assertEquals(Phase.FUZZING, schedule.next(0.0, 0.0, batchesLeft = true))
        assertEquals(Phase.FUZZING, schedule.next(11.9 * 3600, 0.0, batchesLeft = true))
    }

    @Test
    fun `PIT runs for the rest of the time`() {
        assertEquals(Phase.MUTATION, schedule.next(12 * 3600.0, 0.0, batchesLeft = true))
        assertEquals(Phase.MUTATION, schedule.next(12 * 3600.0, 35 * 3600.0, batchesLeft = true))
    }

    @Test
    fun `the fuzzing continues if PIT has no more batches`() {
        assertEquals(Phase.FUZZING, schedule.next(12 * 3600.0, 10 * 3600.0, batchesLeft = false))
    }

    @Test
    fun `the run is complete when the time of both phases is over`() {
        assertNull(schedule.next(12 * 3600.0, 36 * 3600.0, batchesLeft = true))
        assertEquals(3600.0, schedule.remaining(12 * 3600.0, 35 * 3600.0))
        assertEquals("47.00", hours(schedule.totalSeconds - schedule.remaining(12 * 3600.0, 35 * 3600.0)))
    }
}
