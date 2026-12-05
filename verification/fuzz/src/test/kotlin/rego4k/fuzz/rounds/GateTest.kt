package rego4k.fuzz.rounds

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import rego4k.fuzz.Fuzzer
import java.io.File

class GateTest {
    @TempDir
    lateinit var dir: File

    private val known get() = File(dir, "known.txt")
    private val fuzzer = Fuzzer(listOf(BuggySort()), workers = 2)

    /** Runs the gate after [change] changed the lines of the known differences. */
    private fun passes(complete: Boolean = true, change: (List<String>) -> List<String>): Boolean {
        known.writeText("")
        fuzzer.gate(Gate(known), update = true, complete = true)
        known.writeText(change(known.readLines()).joinToString("\n"))
        return fuzzer.gate(Gate(known), update = false, complete)
    }

    @Test
    fun `the gate passes with its known differences, and update writes them`() {
        assertTrue(passes { it })
        assertEquals(BuggySort().round(Gate.SEED, Indexes(count = 100), 1).broken.map { it.case.name }.toSet(), known.readLines().filter { !it.startsWith("#") }.map { it.substringBefore('\t') }.toSet())
    }

    @Test
    fun `the gate fails for a new difference, for a difference with another outcome, and for a difference that is gone`() {
        assertFalse(passes { it.dropLast(1) })
        assertFalse(passes { it.dropLast(1) + (it.last() + "0") })
        assertFalse(passes { it + "g1-999\tVALUES\t000000000000" })
    }

    @Test
    fun `a gate with only some targets does not know which differences are gone`() {
        assertTrue(passes(complete = false) { it + "g1-999\tVALUES\t000000000000" })
    }
}
