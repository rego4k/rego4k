package rego4k.stdlib.globs

import rego4k.builtins.BuiltinException
import rego4k.values.Str
import rego4k.stdlib.globs.GlobLexer.Type
import java.util.BitSet
import rego4k.optins.Rego4kVolatile

/**
 * A glob pattern with the syntax and the semantics of gobwas/glob v1.1.0, the glob library of OPA:
 * - `*` matches any sequence of runes except the [separators].
 * - `**` matches any sequence of runes.
 * - `?` matches one rune except a separator.
 * - `[abc]`, `[a-z]`, `[!abc]` and `[!a-z]` match one rune of a class. Only `!` negates a class. A class can match a separator.
 * - `{a,b}` matches one of the alternatives.
 * - `\` makes the next rune literal.
 *
 * As in gobwas, the matcher reads a byte of the input that is not UTF-8 as one rune. A wildcard, a class and a separator
 * read it as U+FFFD. A text compares bytes, so the text U+FFFD does not match such a byte.
 *
 * The parser follows `Compiler.Compile` in `parse.go`. The matcher does not port the backtracking of `match.go`:
 * it computes the set of the end positions of each node, so that the time is polynomial for each pattern.
 */
@Rego4kVolatile class GlobPattern(pattern: Str, private val separators: Set<Int>) {
    private val root: Node = Parser(GlobLexer(pattern)).parse()

    fun matches(s: Str): Boolean {
        val runes = ArrayList<Int>()
        s.forEachRune(onRune = { runes += it }, onInvalidByte = { runes += INVALID })
        val input = runes.toIntArray()
        return root.ends(input, BitSet().apply { set(0) })[input.size]
    }

    /** A node of the pattern. [ends] gives the positions after a match of the node from each position of `starts`. */
    private sealed interface Node {
        fun ends(input: IntArray, starts: BitSet): BitSet
    }

    private class Text(val runes: IntArray) : Node {
        override fun ends(input: IntArray, starts: BitSet) = BitSet().also { ends ->
            starts.stream().filter { it + runes.size <= input.size && runes.indices.all { i -> input[it + i] == runes[i] } }
                .forEach { ends.set(it + runes.size) }
        }
    }

    /** A node that matches one rune: `?` or a class. */
    private class OneRune(val accepts: (Int) -> Boolean) : Node {
        override fun ends(input: IntArray, starts: BitSet) = BitSet().also { ends ->
            starts.stream().filter { it < input.size && accepts(rune(input[it])) }.forEach { ends.set(it + 1) }
        }
    }

    /** `*` (with [separators]) or `**` (with no separators): a position after a run of runes that are not separators. */
    private class Star(val separators: Set<Int>) : Node {
        override fun ends(input: IntArray, starts: BitSet) = BitSet().also { ends ->
            var reached = false
            for (i in 0..input.size) {
                reached = starts[i] || (reached && rune(input[i - 1]) !in separators)
                if (reached) ends.set(i)
            }
        }
    }

    private companion object {
        /** A byte of the input that is not UTF-8. A text never has it, because the lexer rejects such a byte. */
        const val INVALID = -2

        /** The rune that a wildcard, a class or a separator reads: U+FFFD for a byte that is not UTF-8. */
        fun rune(r: Int) = if (r == INVALID) 0xFFFD else r
    }

    private class Sequence(val nodes: List<Node>) : Node {
        override fun ends(input: IntArray, starts: BitSet) = nodes.fold(starts) { positions, node -> node.ends(input, positions) }
    }

    private class Alternatives(val alternatives: List<Node>) : Node {
        override fun ends(input: IntArray, starts: BitSet) = BitSet().also { ends -> alternatives.forEach { ends.or(it.ends(input, starts)) } }
    }

    private inner class Parser(val lexer: GlobLexer) {
        /** The lexer gives `,` and `}` only in a group. Thus the top-level sequence ends at the end of the pattern. */
        fun parse(): Node = Sequence(sequence().first)

        /** The nodes until the end of the pattern, or until the `,` or `}` of the current alternative. */
        private fun sequence(): Pair<List<Node>, Type> {
            val nodes = mutableListOf<Node>()
            while (true) {
                val token = lexer.next()
                when (token.type) {
                    Type.EOF, Type.TERM_SEPARATOR, Type.TERMS_CLOSE -> return nodes to token.type
                    Type.ERROR -> syntaxError(token.data)
                    Type.SINGLE -> nodes += OneRune { it !in separators }
                    Type.TEXT -> nodes += Text(token.data.codePoints().toArray())
                    Type.RANGE_OPEN -> nodes += range()
                    Type.ANY -> nodes += Star(separators)
                    Type.SUPER -> nodes += Star(emptySet())
                    Type.TERMS_OPEN -> nodes += alternatives()
                    else -> syntaxError("unexpected token ${token.type.name.lowercase()}<\"${token.data}\">")
                }
            }
        }

        /** The alternatives after a `{`, until its `}`. */
        private fun alternatives(): Node {
            val alternatives = mutableListOf<Node>()
            while (true) {
                val (nodes, end) = sequence()
                alternatives += Sequence(nodes)
                if (end == Type.TERMS_CLOSE) return Alternatives(alternatives)
                if (end == Type.EOF) syntaxError("unclosed `{`")
            }
        }

        /** The class after a `[`, until its `]`. Go's `parseRange`. */
        private fun range(): Node {
            var not = false
            var lo = -1
            var hi = -1
            var chars: Set<Int>? = null
            while (true) {
                val token = lexer.next()
                when (token.type) {
                    Type.EOF -> syntaxError("unclosed `[`")
                    Type.ERROR -> syntaxError(token.data)
                    Type.NOT -> not = true
                    Type.RANGE_LO -> lo = token.data.codePointAt(0)
                    Type.RANGE_HI -> {
                        hi = token.data.codePointAt(0)
                        if (hi < lo) syntaxError("range hi character is less than lo")
                    }
                    Type.TEXT -> chars = token.data.codePoints().toArray().toSet()
                    Type.RANGE_CLOSE -> {
                        val isRange = lo >= 0 && hi >= 0
                        val set = chars
                        if ((set != null) == isRange) syntaxError("could not parse range")
                        return if (set == null) OneRune { (it in lo..hi) != not } else OneRune { (it in set) != not }
                    }
                    else -> {}
                }
            }
        }

        private fun syntaxError(reason: String): Nothing = throw BuiltinException("glob: syntax error at ${lexer.offset}: $reason")
    }
}
