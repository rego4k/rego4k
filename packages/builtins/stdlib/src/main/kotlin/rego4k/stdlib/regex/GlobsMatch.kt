package rego4k.stdlib.regex

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.stdlib.codepoints.cps
import rego4k.values.*

/**
 * `regex.globs_match`. Returns true if two "glob regexes" can match a common string.
 * A glob regex contains literals, `.` and `[...]` classes. A `*` or a `+` can follow each of these.
 * This builtin follows github.com/yashtewari/glob-intersection.
 */
internal object GlobsMatch {
    private class CharSet(val ranges: List<IntRange>, val negated: Boolean, val any: Boolean = false) {
        fun contains(c: Int) = any || (ranges.any { c in it } != negated)
        fun intersects(o: CharSet): Boolean {
            if (any) return o.nonEmpty()
            if (o.any) return nonEmpty()
            // The candidate points are the range bounds of both sets, 0 and max.
            val points = (ranges + o.ranges).flatMap { listOf(it.first, it.last, it.first - 1, it.last + 1) } + listOf(0, 0x10FFFF)
            return points.filter { it in 0..0x10FFFF }.any { contains(it) && o.contains(it) }
        }
        fun nonEmpty() = any || !negated && ranges.isNotEmpty() || negated
    }

    private class Token(val set: CharSet, val star: Boolean)

    private fun invalid(input: String, pos: Int, msg: String): Nothing =
        throw BuiltinException("input:$input, pos:$pos, $msg: the input provided is invalid")

    private fun parse(p: String): List<Token> {
        val out = ArrayList<Token>()
        var i = 0
        val cps = p.cps()
        while (i < cps.size) {
            val c = cps[i]
            val set: CharSet = when (c) {
                '.'.code -> { i++; CharSet(emptyList(), false, any = true) }
                '['.code -> {
                    var j = i + 1
                    var neg = false
                    if (j < cps.size && cps[j] == '^'.code) { neg = true; j++ }
                    val ranges = ArrayList<IntRange>()
                    while (j < cps.size && cps[j] != ']'.code) {
                        var a = cps[j]
                        if (a == '\\'.code && j + 1 < cps.size) { j++; a = cps[j] }
                        if (j + 2 < cps.size && cps[j + 1] == '-'.code && cps[j + 2] != ']'.code) {
                            var bch = cps[j + 2]; var k = j + 2
                            if (bch == '\\'.code && k + 1 < cps.size) { k++; bch = cps[k] }
                            ranges += a..bch; j = k + 1
                        } else { ranges += a..a; j++ }
                    }
                    if (j >= cps.size) invalid(p, cps.size, "set-open '[' with no closing ']'")
                    i = j + 1
                    CharSet(ranges, neg)
                }
                ']'.code -> invalid(p, i + 1, "set-close ']' with no preceding '['")
                '*'.code, '+'.code -> invalid(p, i + 1, "flag '${c.toChar()}' with no preceding character")
                '\\'.code -> {
                    if (i + 1 >= cps.size) invalid(p, i + 1, "escape '\\' at end of input")
                    val ch = cps[i + 1]; i += 2; CharSet(listOf(ch..ch), false)
                }
                else -> { i++; CharSet(listOf(c..c), false) }
            }
            if (i < cps.size && cps[i] == '*'.code) { out += Token(set, true); i++ }
            else if (i < cps.size && cps[i] == '+'.code) { out += Token(set, false); out += Token(set, true); i++ }
            else out += Token(set, false)
        }
        return out
    }

    /** Reachability in the product automaton. The positions are (i, j), one in each token list. */
    private fun intersect(a: List<Token>, b: List<Token>): Boolean {
        val seen = HashSet<Pair<Int, Int>>()
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack += 0 to 0
        while (stack.isNotEmpty()) {
            val (i, j) = stack.removeLast()
            if (!seen.add(i to j)) continue
            if (i == a.size && j == b.size) return true
            // Epsilon step: skip a starred token.
            if (i < a.size && a[i].star) stack += (i + 1) to j
            if (j < b.size && b[j].star) stack += i to (j + 1)
            if (i < a.size && j < b.size && a[i].set.intersects(b[j].set)) {
                // Consume one char in both lists. A starred token can stay.
                val ni = listOf(i + 1) + if (a[i].star) listOf(i) else emptyList()
                val nj = listOf(j + 1) + if (b[j].star) listOf(j) else emptyList()
                for (x in ni) for (y in nj) stack += x to y
            }
        }
        return false
    }

    val all = listOf(
        Builtin("regex.globs_match", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.BOOLEAN)) { args -> Bool(intersect(parse(args.str(0)), parse(args.str(1)))) },
    )
}
