package rego4k.soak.batches

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class MutantsTest {
    @TempDir
    lateinit var dir: File

    private fun mutation(status: String, line: Int) = """
        <mutation detected='${status != "SURVIVED"}' status='$status' numberOfTestsRun='1'><sourceFile>Num.kt</sourceFile>
        <mutatedClass>rego4k.values.Num</mutatedClass><mutatedMethod>plus</mutatedMethod><methodDescription>()V</methodDescription>
        <lineNumber>$line</lineNumber><mutator>org.pitest.mutationtest.engine.gregor.mutators.MathMutator</mutator>
        <indexes><index>5</index></indexes><blocks><block>1</block></blocks><killingTest/>
        <description>Replaced integer addition with subtraction</description></mutation>
    """.trimIndent()

    @Test
    fun `the mutants of the report of PIT give the score of the batch`() {
        val statuses = listOf("KILLED", "KILLED", "SURVIVED", "NO_COVERAGE", "TIMED_OUT", "MEMORY_ERROR", "RUN_ERROR")
        File(dir, "mutations.xml").writeText("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<mutations partial=\"true\">\n" +
            statuses.mapIndexed { i, s -> mutation(s, i + 10) }.joinToString("\n") + "\n</mutations>\n")
        val mutants = mutants(dir)
        assertEquals(Mutant("SURVIVED", "rego4k.values.Num", 12, "MathMutator", "Replaced integer addition with subtraction"), mutants[2])
        assertEquals(Score(killed = 2, survived = 1, noCoverage = 1, timedOut = 1, runErrors = 2), Score.of(mutants))
        assertEquals(listOf(2, 1, 1, 1, 2), Score.of(mutants).columns)
    }

    @Test
    fun `a batch without mutants has no report`() {
        assertEquals(emptyList<Mutant>(), mutants(dir))
    }
}
