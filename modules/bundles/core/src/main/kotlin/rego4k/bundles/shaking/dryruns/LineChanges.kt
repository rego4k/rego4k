package rego4k.bundles.shaking.dryruns

import rego4k.optins.Rego4kVolatile

/**
 * The lines of [original] and [new], as [DryRunLine]s in order: the lines of a longest common subsequence of the two
 * texts are kept, the other lines of [original] are deleted, and the other lines of [new] are added. Thus the kept and
 * the deleted lines give [original], and the kept and the added lines give [new].
 *
 * ```
 * lineChanges("a\nb\nc\n", "a\n\nc\n")   // KEPT a, DELETED b, ADDED "", KEPT c
 * ```
 *
 * A text has a line for each `\n`, and one more line if it does not end with `\n`. An empty text has no lines.
 * The function uses Hirschberg's algorithm: it needs time for the product of the numbers of lines, and memory for the
 * number of lines of [new]. The lines at the start and at the end that the texts have in common cost no more time.
 */
@Rego4kVolatile fun lineChanges(original: String, new: String): List<DryRunLine> {
    val a = lines(original)
    val b = lines(new)
    val changes = ArrayList<LineChange>()
    val prefix = a.zip(b).takeWhile { (x, y) -> x == y }.size
    val suffix = a.drop(prefix).reversed().zip(b.drop(prefix).reversed()).takeWhile { (x, y) -> x == y }.size
    repeat(prefix) { changes += LineChange.KEPT }
    diff(a.subList(prefix, a.size - suffix), b.subList(prefix, b.size - suffix), changes)
    repeat(suffix) { changes += LineChange.KEPT }
    var row = 0
    var shakenRow = 0
    return changes.map { change ->
        when (change) {
            LineChange.KEPT -> DryRunLine(change, a[row], ++row, ++shakenRow)
            LineChange.DELETED -> DryRunLine(change, a[row], ++row, null)
            LineChange.ADDED -> DryRunLine(change, b[shakenRow], null, ++shakenRow)
        }
    }
}

private fun lines(text: String): List<String> = if (text.isEmpty()) emptyList() else text.removeSuffix("\n").split('\n')

/**
 * Adds to [changes] the changes that make [b] from [a], in order. Hirschberg's algorithm divides [a] at its middle, and
 * divides [b] at the place where the two halves of [a] have the longest common subsequences with the two parts of [b].
 */
private fun diff(a: List<String>, b: List<String>, changes: MutableList<LineChange>) {
    when {
        a.isEmpty() -> repeat(b.size) { changes += LineChange.ADDED }
        b.isEmpty() -> repeat(a.size) { changes += LineChange.DELETED }
        a.size == 1 -> {
            val match = b.indexOf(a[0])
            if (match < 0) {
                changes += LineChange.DELETED
                repeat(b.size) { changes += LineChange.ADDED }
            } else {
                repeat(match) { changes += LineChange.ADDED }
                changes += LineChange.KEPT
                repeat(b.size - match - 1) { changes += LineChange.ADDED }
            }
        }
        else -> {
            val middle = a.size / 2
            val before = lcsLengths(a.subList(0, middle), b)
            val after = lcsLengths(a.subList(middle, a.size).reversed(), b.reversed())
            val split = (0..b.size).maxBy { before[it] + after[b.size - it] }
            diff(a.subList(0, middle), b.subList(0, split), changes)
            diff(a.subList(middle, a.size), b.subList(split, b.size), changes)
        }
    }
}

/** The length of the longest common subsequence of [a] and each start of [b]: the value at `j` is for the first `j` lines of [b]. */
private fun lcsLengths(a: List<String>, b: List<String>): IntArray {
    var lengths = IntArray(b.size + 1)
    for (line in a) {
        val next = IntArray(b.size + 1)
        for (j in b.indices) next[j + 1] = if (line == b[j]) lengths[j] + 1 else maxOf(lengths[j + 1], next[j])
        lengths = next
    }
    return lengths
}
