package rego4k.bundles.shaking.dryruns

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import rego4k.bundles.shaking.dryruns.LineChange.ADDED
import rego4k.bundles.shaking.dryruns.LineChange.DELETED
import rego4k.bundles.shaking.dryruns.LineChange.KEPT
import kotlin.random.Random

class LineChangesTest {
    @Test
    fun `a line that the new text does not have is deleted, and a line that only the new text has is added`() {
        assertEquals(
            listOf(
                DryRunLine(KEPT, "a", 1, 1),
                DryRunLine(DELETED, "b", 2, null),
                DryRunLine(ADDED, "", null, 2),
                DryRunLine(KEPT, "c", 3, 3),
            ),
            lineChanges("a\nb\nc\n", "a\n\nc\n"),
        )
    }

    @Test
    fun `an empty text has no lines, and a text without a newline at its end has a last line`() {
        assertEquals(listOf(DryRunLine(DELETED, "a", 1, null), DryRunLine(DELETED, "b", 2, null)), lineChanges("a\nb", ""))
        assertEquals(listOf(DryRunLine(ADDED, "a", null, 1)), lineChanges("", "a\n"))
        assertEquals(emptyList<DryRunLine>(), lineChanges("", ""))
    }

    /** The kept lines are a longest common subsequence: a dynamic program over the whole table gives its length. */
    @Test
    fun `the lines give both texts back, and the kept lines are as many as possible`() {
        val random = Random(7)
        repeat(500) {
            val a = List(random.nextInt(12)) { "abc"[random.nextInt(3)].toString() }
            val b = List(random.nextInt(12)) { "abcd"[random.nextInt(4)].toString() }
            val lines = lineChanges(a.joinToString("") { "$it\n" }, b.joinToString("") { "$it\n" })
            assertEquals(a, lines.filter { it.change != ADDED }.map { it.text }, "$a $b")
            assertEquals(b, lines.filter { it.change != DELETED }.map { it.text }, "$a $b")
            assertEquals(a.indices.map { it + 1 }, lines.mapNotNull { it.row })
            assertEquals(b.indices.map { it + 1 }, lines.mapNotNull { it.shakenRow })
            assertEquals(lcs(a, b), lines.count { it.change == KEPT }, "$a $b")
        }
    }

    private fun lcs(a: List<String>, b: List<String>): Int {
        val table = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices) for (j in b.indices) {
            table[i + 1][j + 1] = if (a[i] == b[j]) table[i][j] + 1 else maxOf(table[i][j + 1], table[i + 1][j])
        }
        return table[a.size][b.size]
    }
}
