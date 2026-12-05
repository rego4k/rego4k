package rego4k.fuzz.records

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import rego4k.fuzz.rounds.BuggySort
import rego4k.fuzz.rounds.Indexes
import rego4k.fuzz.rounds.Sample
import rego4k.fuzz.rounds.round
import rego4k.fuzz.rounds.samples
import java.io.File
import java.time.Duration
import java.time.Instant

class RecordsTest {
    @TempDir
    lateinit var dir: File

    private val facts = RunFacts("abc123", "1.23.0", "Temurin 21", "Linux", Instant.parse("2026-12-05T02:00:00Z"))

    private fun report(records: Records, day: String = "2026-12-05") =
        Report("Nightly run", "complete", facts.copy(start = Instant.parse("${day}T02:00:00Z")), Duration.ofMinutes(5), listOf(FuzzSection(records, listOf("test/sort", "test/other"))))

    @Test
    fun `a known key is not a finding, a new key is, and a key that comes again counts`() {
        fun sample(key: String, seed: Long) = Sample(key, "t", seed, 4, "g$seed-4", 1, "text")
        val first = merged(emptyList(), listOf(sample("A", 7), sample("KNOWN", 7), sample("B", 7)), setOf("t | KNOWN"), round = 2)
        assertEquals(listOf(Finding(1, "t | A", "t", "7", "g7-4", "4", 2, 1), Finding(2, "t | B", "t", "7", "g7-4", "4", 2, 1)), first)
        val second = merged(first, listOf(sample("B", 9), sample("C", 9)), emptySet(), round = 3)
        assertEquals(listOf(1 to 1, 2 to 2, 3 to 1), second.map { it.id to it.seen })
        assertEquals(second[2], Finding.of(Table(File(dir, "x.tsv"), listOf("id", "key", "target", "seed", "case", "index", "round", "seen", "file")).also { it.write(listOf(second[2].values)) }.rows().single()))
    }

    @Test
    fun `the report has the summary, the problems, the targets and each finding with its command`() {
        val records = Records(dir)
        val round = BuggySort().round(7, Indexes(count = 200), 2)
        records.add(round, round.samples(2), "1.0", "9.0")
        records.add(round, round.samples(2), "1.0", "9.0")
        val text = report(records).text()
        val finding = records.findings.first { it.key == "test/sort | VALUES" }
        assertEquals(2, finding.seen)
        listOf(
            "# Nightly run, 2026-12-05", "**2 findings in 400 cases of 1 targets.**", "`abc123`", "| OPA | 1.23.0 |",
            "- The target `test/other` examined no case.", "the list is empty (", "| `test/sort` | 2 | 400 |",
            "`./gradlew fuzz -Ptargets=test/sort -Pseed=7 -Pcase=${finding.index}`", "numbers: [",
        ).forEach { assertTrue(it in text, "the report has: $it\n$text") }
    }

    @Test
    fun `the history has the newest run first, and a run with findings in other targets is news`() {
        File(dir, "README.md").writeText("# Reports\n\n| date | run |\n| --- | --- |\n\nThe end.\n")
        val history = History(dir)
        val clean = report(Records(File(dir, "clean")))
        assertTrue(history.isNews(clean), "there is no earlier report")
        assertEquals("2026-12-05-nightly-run.md", history.add(clean).name)
        history.add(report(Records(File(dir, "clean")), "2026-12-06"))
        history.add(clean)
        val lines = File(dir, "README.md").readLines()
        assertEquals(listOf("| 2026-12-06 |", "| 2026-12-05 |"), lines.filter { it.startsWith("| 2026") }.map { it.take(14) })
        assertEquals("The end.", lines.last())
        assertFalse(history.isNews(report(Records(File(dir, "clean")), "2026-12-07")))

        val broken = Records(File(dir, "broken"))
        val round = BuggySort().round(7, Indexes(count = 200), 2)
        broken.add(round, round.samples(2), "1.0", "9.0")
        assertTrue(history.isNews(report(broken)))
    }

    @Test
    fun `a table reads a file with other columns`() {
        val file = File(dir, "old.tsv").apply { writeText("b\tc\n1\t2\n") }
        assertEquals(listOf(mapOf("a" to "", "b" to "1", "c" to "2")), Table(file, listOf("a", "b")).rows())
        val table = Table(File(dir, "new.tsv"), listOf("a", "b"))
        table.append(listOf("x\ty", "line 1\nline 2"))
        assertEquals(listOf(mapOf("a" to "x y", "b" to "line 1 line 2")), table.rows())
    }

    @Test
    fun `the facts of a run go to its directory and back`() {
        assertFalse(RunFacts.exists(dir))
        facts.write(dir)
        assertEquals(facts, RunFacts.read(dir))
    }
}
