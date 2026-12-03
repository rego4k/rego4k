package rego4k.soak

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import rego4k.soak.batches.Batch
import rego4k.soak.batches.Target
import java.io.File

class StateTest {
    @TempDir
    lateinit var dir: File

    @Test
    fun `a new start reads the progress of an earlier start`() {
        State(dir).apply {
            hours = 48.0
            addSeconds(Phase.FUZZING, 100.0)
            addSeconds(Phase.FUZZING, 50.0)
            pendingSeed = 42
            rounds.append(listOf(1, "suite", 0, "done", 10, 7000, 3, 2, 1, "1.5", "9.0"))
        }
        State(dir).apply {
            assertEquals(48.0, hours)
            assertEquals(150.0, seconds(Phase.FUZZING))
            assertEquals(0.0, seconds(Phase.MUTATION))
            assertEquals(42L, pendingSeed)
            pendingSeed = null
            assertEquals(listOf(listOf("1", "suite", "0", "done", "10", "7000", "3", "2", "1", "1.5", "9.0")), rounds.rows())
        }
        assertNull(State(dir).pendingSeed)
    }

    @Test
    fun `a table keeps each row on one line`() {
        val table = Table(File(dir, "t.tsv"), listOf("a", "b"))
        table.append(listOf("x\ty", "line 1\nline 2"))
        assertEquals(listOf(listOf("x y", "line 1 line 2")), table.rows())
        table.write(emptyList())
        assertEquals(emptyList<List<String>>(), table.rows())
    }

    @Test
    fun `the report has the findings, the batches and the surviving mutants`() {
        val state = State(dir)
        state.findings.append(listOf(1, "VALUES | calls: plus", "opa eval", 7, "g7-3/original", "original", 2, 1, "findings/1.yaml"))
        state.batches.append(listOf("core/rego4k.values", "rego4k.values", "done", 2, 600, 9, 1, 0, 0, 0, "3.0", "8.0"))
        state.batches.append(listOf("core/rego4k.caches", "rego4k.caches", "failed (exit code 1)", 2, 3, 0, 0, 0, 0, 0, "3.0", "8.0"))
        File(dir, "mutation/core_rego4k.caches").mkdirs()
        File(dir, "mutation/core_rego4k.caches/pit.log").writeText("start\nException in thread \"main\" org.pitest.util.PitError: \nmore\n")
        state.survivors.append(listOf("core/rego4k.values", "rego4k.values.Num", 12, "MathMutator", "Replaced addition with subtraction"))
        val target = Target("core", dir, emptyList(), emptyList(), emptyList(), emptyList())
        val batches = listOf(Batch(target, listOf("rego4k.values"), listOf("rego4k.values.Num"), 10), Batch(target, listOf("rego4k.caches"), emptyList(), 5),
            Batch(target, listOf("rego4k.lsp"), emptyList(), 5))
        Report(state, Schedule(1.0), batches).write("running")
        val report = state.report.readText()
        listOf(
            "Status: **running**",
            "**1 new differences from OPA**",
            "[findings/1.yaml](findings/1.yaml)",
            "| core/rego4k.values | rego4k.values | done | 2 | 600 | 9 | 1 | 0 | 0 | 0 | 3.0 | 8.0 | [index.html](mutation/core_rego4k.values/index.html) |",
            "PIT: 1 of 3 batches done (1 packages), 1 failed. Killed 9, **survived 1**",
            "1 batches are not done: `core/rego4k.lsp`",
            "- `core/rego4k.caches`: failed (exit code 1). `Exception in thread \"main\" org.pitest.util.PitError:` See [pit.log](mutation/core_rego4k.caches/pit.log).",
            "  - `rego4k.values.Num` line 12: MathMutator: Replaced addition with subtraction",
        ).forEach { assertTrue(it in report, "the report has: $it\n$report") }
    }
}
