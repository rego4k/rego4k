package rego4k.stdlib.semver

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** The tests of [Semver.parse] and [Semver.compare]. */
class SemverTest {
    @Test
    fun `parse reads an optional v, the numbers and the pre-release`() {
        val v = Semver.parse("v1.2.3-rc.1+build")!!
        assertEquals(listOf(1L, 2L, 3L), listOf(v.major, v.minor, v.patch))
        assertEquals("rc.1", v.preRelease)
        assertNull(Semver.parse("1.2"))
        assertNull(Semver.parse("01.2.3"))
    }

    @Test
    fun `compare orders the numbers, and a pre-release comes before its release`() {
        assertEquals(-1, Semver.compare(Semver.parse("1.2.3")!!, Semver.parse("1.10.0")!!))
        assertEquals(-1, Semver.compare(Semver.parse("1.0.0-alpha")!!, Semver.parse("1.0.0")!!))
        assertEquals(0, Semver.compare(Semver.parse("1.0.0+a")!!, Semver.parse("1.0.0+b")!!))
    }
}
