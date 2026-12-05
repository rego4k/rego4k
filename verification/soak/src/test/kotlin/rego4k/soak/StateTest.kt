package rego4k.soak

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import rego4k.soak.batches.Batch
import rego4k.soak.batches.MutationSection
import rego4k.soak.batches.Target
import java.io.File

class StateTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `a new start reads the progress of an earlier start`() {
        State(dir).apply {
            addSeconds(Phase.FUZZING, 100.0)
            addSeconds(Phase.FUZZING, 50.0)
            pendingSeed = 42
            fixedTargetsDone = true
        }
        State(dir).apply {
            assertEquals(150.0, seconds(Phase.FUZZING))
            assertEquals(0.0, seconds(Phase.MUTATION))
            assertEquals(42L, pendingSeed)
            assertTrue(fixedTargetsDone)
            pendingSeed = null
        }
        assertNull(State(dir).pendingSeed)
        assertFalse(State(File(dir, "new")).fixedTargetsDone)
    }

    @Test
    fun `the section of PIT has the score of each package, the surviving mutants, and the batches that failed or did not start`() {
        val state = State(dir)
        state.batches.append(listOf("core/rego4k.values", "rego4k.values", "done", 2, 600, 9, 1, 0, 0, 0, "3.0", "8.0"))
        state.batches.append(listOf("core/rego4k.caches", "rego4k.caches", "failed (exit code 1)", 2, 3, 0, 0, 0, 0, 0, "3.0", "8.0"))
        File(dir, "mutation/core_rego4k.caches").mkdirs()
        File(dir, "mutation/core_rego4k.caches/pit.log").writeText("start\nException in thread \"main\" org.pitest.util.PitError: \nmore\n")
        state.survivors.append(listOf("core/rego4k.values", "rego4k.values.Num", 12, "MathMutator", "Replaced addition with subtraction"))
        val target = Target("core", dir, emptyList(), emptyList(), emptyList(), emptyList())
        val batches = listOf(Batch(target, listOf("rego4k.values"), emptyList(), 10), Batch(target, listOf("rego4k.caches"), emptyList(), 5),
            Batch(target, listOf("rego4k.lsp"), emptyList(), 5))
        val section = MutationSection(dir, state.batches.rows(), state.survivors.rows(), batches)
        assertEquals("PIT killed 90.0% of 10 mutants in 1 packages", section.result)
        assertEquals(listOf(
            "PIT, `core/rego4k.caches`: failed (exit code 1). `Exception in thread \"main\" org.pitest.util.PitError:`",
            "PIT did not start 1 of 3 batches: `core/rego4k.lsp`.",
        ), section.problems)
        listOf("| `rego4k.values` | 90.0% | 10 | 1 | 0 | 0 | 0 |", "- `rego4k.values.Num`: line 12, Replaced addition with subtraction")
            .forEach { assertTrue(it in section.text, "the section has: $it\n${section.text}") }
    }
}
