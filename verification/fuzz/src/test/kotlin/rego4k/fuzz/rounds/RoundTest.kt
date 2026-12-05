package rego4k.fuzz.rounds

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertInstanceOf
import org.junit.jupiter.api.assertThrows
import rego4k.fuzz.targets.Examiner
import rego4k.fuzz.targets.Fault
import rego4k.fuzz.targets.Target
import rego4k.fuzz.targets.Verdict
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class RoundTest {
    private val round = BuggySort().round(seed = 7, Indexes(count = 300), workers = 3)

    @Test
    fun `a round counts the cases, and finds the cases that break the property`() {
        val cases = (0 until 300).flatMap { BuggySort().cases(7, it) }
        assertEquals(300, round.examined)
        assertEquals(mapOf("the list is empty" to cases.count { it.numbers.isEmpty() }), round.skipped)
        val wrong = cases.filter { it.numbers.distinct() != it.numbers || 13 in it.numbers }
        assertEquals(wrong.map { it.name }, round.broken.map { it.case.name })
    }

    @Test
    fun `a sample of each fault is the smallest case, and an exception is a fault`() {
        val samples = round.samples(workers = 3)
        assertEquals(setOf("VALUES", "CRASH | java.lang.IllegalStateException: unlucky"), samples.map { it.key }.toSet())
        val twice = samples.single { it.key == "VALUES" }.reproduction
        assertTrue(Regex("numbers: \\[(\\d+), \\1]\nactual: \\[\\1]\n").matches(twice), twice)
        assertTrue(samples.single { it.key != "VALUES" }.reproduction.endsWith("numbers: [13]\n"))
    }

    @Test
    fun `the index of a finding gives the same case again`() {
        val broken = round.broken.last()
        val again = BuggySort().round(seed = 7, Indexes(broken.index, 1), workers = 1)
        assertEquals(listOf(broken.case), again.broken.map { it.case })
    }

    @Test
    fun `a round ends after the last case of a fixed set, or after its time`() {
        assertEquals(20, BuggySort(count = 20).round(1, Indexes(), workers = 1).examined)
        val timed = BuggySort().round(1, Indexes(time = 50.milliseconds), workers = 2)
        assertTrue(timed.examined > 0 && timed.time < 20.seconds)
    }

    @Test
    fun `an examiner that takes too long is a fault, and the next case gets a new examiner`() {
        var examiners = 0
        val target = object : Target<Numbers> by BuggySort() {
            override fun examiner(): Examiner<Numbers> {
                examiners++
                return Examiner { case ->
                    if (case.size == 0) Thread.sleep(60_000)
                    Verdict.Holds
                }
            }
        }
        Examination(target, 200.milliseconds).use { examination ->
            val fault = assertInstanceOf<Fault>(examination.examine(Numbers("slow", emptyList())))
            assertEquals(Fault.TIMEOUT, fault.kind)
            assertTrue("Thread.sleep" in fault.reproduction, fault.reproduction)
            assertEquals(Verdict.Holds, examination.examine(Numbers("fast", listOf(1))))
            assertEquals(2, examiners)
        }
    }

    @Test
    fun `if a target cannot make its cases, the round fails`() {
        val target = object : Target<Numbers> by BuggySort() {
            override fun cases(seed: Long, index: Int): List<Numbers> = error("no cases")
        }
        assertThrows<IllegalStateException> { target.round(1, Indexes(count = 1), workers = 1) }
    }
}
