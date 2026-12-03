package rego4k.re2

import rego4k.builtins.BuiltinException
import rego4k.optins.Rego4kVolatile

/**
 * The limits of Go's regex parser (`regexp/syntax/parse.go`). re2j does not have them. Without them, a short pattern
 * can make re2j use all the memory, for example `((a{1000}){1000}){1000}`, or overflow the stack, for example 50000
 * nested groups. Go rejects a pattern in these cases:
 * - The counted repetitions in a counted repetition make more than 1000 copies, for example `(a{100}){100}`:
 *   "invalid repeat count".
 * - The parse tree is higher than 1000: "expression nests too deeply".
 * - The program has more than 3355443 instructions: "expression too large".
 *
 * [check] reads the structure of the pattern (groups, alternatives, repetitions and atoms) and calculates Go's size
 * and height of each node. It merges a sequence of literals into one node, and a sequence of alternatives of one
 * character into one class, as Go does. It does not factor out the common prefixes of alternatives, as Go does. Thus
 * its size of such an alternation can be larger than Go's size. It does not report syntax errors: when it finds one,
 * it stops, and re2j reports the error.
 */
@Rego4kVolatile object GoParserLimits {
    /** Throws a [BuiltinException] with Go's message if [pattern] is over a limit of Go's parser. */
    fun check(pattern: String) = Reader(pattern).read()
}

private const val MAX_HEIGHT = 1000
private const val MAX_SIZE = (128L shl 20) / 40
private const val MAX_COPIES = 1000

/** A counted repetition: `{n}`, `{n,}` or `{n,m}`, with an optional `?` for a lazy repetition. */
private val COUNT = Regex("""\{(\d+)(,?)(\d*)}\??""")

private enum class Kind { LITERAL, CHARACTER, OTHER }

/**
 * A node of Go's parse tree: its size in instructions, its height, and the copies that its counted repetitions make.
 * A [Kind.LITERAL] node is a sequence of [size] literal characters. A [Kind.CHARACTER] node matches one character.
 */
private class Node(val size: Long, val height: Int, val copies: Long, val kind: Kind = Kind.OTHER) {
    val isOneCharacter get() = kind == Kind.CHARACTER || kind == Kind.LITERAL && size == 1L
}

private val LITERAL = Node(1, 1, 1, Kind.LITERAL)
private val CHARACTER = Node(1, 1, 1, Kind.CHARACTER)
private val ASSERTION = Node(1, 1, 1)

/** A group that is open: its alternatives, the nodes of its current alternative, and its last atom. */
private class Group(val isCapture: Boolean) {
    val alternatives = ArrayList<Node>()
    val items = ArrayList<Node>()
    var last: Node? = null
    var lastIsRepeated = false
}

/** Reads the structure of [pattern], and makes the nodes in the order of Go's parser. */
private class Reader(private val pattern: String) {
    private val groups = arrayListOf(Group(isCapture = false))
    private val group get() = groups.last()

    fun read() {
        var i = 0
        while (i < pattern.length) {
            i = when (pattern[i]) {
                '\\' -> escape(i)
                '[' -> {
                    atom(CHARACTER)
                    classEnd(pattern, i)
                }
                '(' -> open(i)
                ')' -> close(i)
                '|' -> {
                    alternative(group)
                    i + 1
                }
                '*', '+', '?' -> {
                    val c = pattern[i]
                    repeat(c.toString(), if (c == '+') 1 else 0, if (c == '?') 1 else -1)
                    if (pattern.startsWith("?", i + 1)) i + 2 else i + 1
                }
                '{' -> count(i)
                '.' -> {
                    atom(CHARACTER)
                    i + 1
                }
                '^', '$' -> {
                    atom(ASSERTION)
                    i + 1
                }
                else -> {
                    atom(LITERAL)
                    i + Character.charCount(pattern.codePointAt(i))
                }
            }
            if (i < 0) return
        }
        if (groups.size == 1) alternation(group)
    }

    /** Makes a node, and throws Go's error if it is over a limit. */
    private fun node(size: Long, height: Int, copies: Long): Node {
        if (height > MAX_HEIGHT) throw BuiltinException("error parsing regexp: expression nests too deeply: `$pattern`")
        if (size > MAX_SIZE) throw BuiltinException("error parsing regexp: expression too large: `$pattern`")
        return Node(size, height, copies)
    }

    private fun atom(atom: Node) {
        flush(group)
        group.last = atom
        group.lastIsRepeated = false
    }

    /** Moves the last atom of [g] into its items. Go merges a literal with the literal before it into one node. */
    private fun flush(g: Group) {
        val last = g.last ?: return
        val previous = g.items.lastOrNull()
        if (last.kind == Kind.LITERAL && previous?.kind == Kind.LITERAL) g.items[g.items.size - 1] = Node(previous.size + last.size, 1, 1, Kind.LITERAL)
        else g.items += last
        g.last = null
    }

    /** Ends the current alternative of [g]: the concatenation of its items. */
    private fun alternative(g: Group) {
        flush(g)
        val items = g.items
        g.alternatives += when (items.size) {
            0 -> ASSERTION
            1 -> items[0]
            else -> node(items.sumOf { it.size }, 1 + items.maxOf { it.height }, items.maxOf { it.copies })
        }
        items.clear()
    }

    /** Ends [g]: the alternation of its alternatives. Go merges a sequence of alternatives of one character into one class. */
    private fun alternation(g: Group): Node {
        alternative(g)
        val alternatives = ArrayList<Node>()
        for (alternative in g.alternatives) {
            if (alternative.isOneCharacter && alternatives.lastOrNull()?.isOneCharacter == true) alternatives[alternatives.size - 1] = CHARACTER
            else alternatives += alternative
        }
        return if (alternatives.size == 1) alternatives[0]
        else node(alternatives.sumOf { it.size } + alternatives.size - 1, 1 + alternatives.maxOf { it.height }, alternatives.maxOf { it.copies })
    }

    /**
     * Applies the repetition [op] to the last atom. The size is Go's `calcSize`. Only a count (`{n,m}`) makes copies:
     * the copies of its atom times m. An open count (`{n,}`) uses n.
     */
    private fun repeat(op: String, min: Int, max: Int) {
        val sub = group.last ?: return
        if (group.lastIsRepeated) return
        val size = when {
            max == -1 && min == 0 -> 2 + sub.size
            max == -1 -> 1 + min * sub.size
            else -> max * sub.size + (max - min)
        }
        val isCount = op.startsWith("{")
        val copies = if (isCount) (if (max == -1) min else max) * sub.copies else sub.copies
        val repeated = node(maxOf(1, size), sub.height + 1, copies)
        if (isCount && (min >= 2 || max >= 2) && copies > MAX_COPIES) throw BuiltinException("error parsing regexp: invalid repeat count: `$op`")
        group.last = repeated
        group.lastIsRepeated = true
    }

    /** Reads the escape at [start]. It returns the index after it, or -1 if the escape does not end. */
    private fun escape(start: Int): Int {
        val end = escapeEnd(pattern, start)
        if (end < 0) return -1
        if (pattern[start + 1] != 'Q') {
            atom(if (pattern[start + 1] in "dDsSwWpP") CHARACTER else if (pattern[start + 1] in "bBAz") ASSERTION else LITERAL)
            return end
        }
        val literalEnd = pattern.indexOf("\\E", end).let { if (it < 0) pattern.length else it }
        repeat(pattern.codePointCount(end, literalEnd)) { atom(LITERAL) }
        return minOf(literalEnd + 2, pattern.length)
    }

    /** Reads the start of the group at [start]: `(`, `(?P<name>`, `(?<name>`, `(?flags:` or only `(?flags)`. */
    private fun open(start: Int): Int {
        if (pattern.startsWith("(?P<", start) || pattern.startsWith("(?<", start)) {
            val end = pattern.indexOf('>', start)
            if (end < 0) return -1
            groups += Group(isCapture = true)
            return end + 1
        }
        if (!pattern.startsWith("(?", start)) {
            groups += Group(isCapture = true)
            return start + 1
        }
        var end = start + 2
        while (end < pattern.length && pattern[end] in "imsU-") end++
        if (end >= pattern.length || pattern[end] != ')' && pattern[end] != ':') return -1
        if (pattern[end] == ':') groups += Group(isCapture = false)
        return end + 1
    }

    /** Reads the end of a group. A group without a capture is not a node in Go. */
    private fun close(start: Int): Int {
        if (groups.size == 1) return -1
        val g = groups.removeLast()
        val content = alternation(g)
        atom(if (g.isCapture) node(2 + content.size, 1 + content.height, content.copies) else content)
        return start + 1
    }

    /** Reads a counted repetition at [start]. If the text is not a count, `{` is a literal. */
    private fun count(start: Int): Int {
        val match = COUNT.matchAt(pattern, start)
        if (match == null) {
            atom(LITERAL)
            return start + 1
        }
        val (min, comma, max) = match.destructured
        val minCount = min.toIntOrNull() ?: return -1
        val maxCount = if (comma.isEmpty()) minCount else if (max.isEmpty()) -1 else max.toIntOrNull() ?: return -1
        if (minCount > MAX_COPIES || maxCount > MAX_COPIES || maxCount != -1 && minCount > maxCount) return -1
        repeat(match.value, minCount, maxCount)
        return start + match.value.length
    }
}

/** The index after the escape at [start], or -1 if the escape does not end. */
private fun escapeEnd(pattern: String, start: Int): Int {
    if (start + 1 >= pattern.length) return -1
    val c = pattern[start + 1]
    return when {
        c in "xpP" && pattern.startsWith("{", start + 2) -> pattern.indexOf('}', start + 2).let { if (it < 0) -1 else it + 1 }
        c == 'x' -> minOf(start + 4, pattern.length)
        c == 'p' || c == 'P' -> minOf(start + 3, pattern.length)
        c in '0'..'7' -> {
            var end = start + 2
            while (end < pattern.length && end < start + 4 && pattern[end] in '0'..'7') end++
            end
        }
        else -> start + 1 + Character.charCount(pattern.codePointAt(start + 1))
    }
}

/** The index after the character class at [start], or -1 if the class does not end. A `]` first in the class is a literal. */
private fun classEnd(pattern: String, start: Int): Int {
    var i = start + 1
    if (pattern.startsWith("^", i)) i++
    var first = true
    while (i < pattern.length && (pattern[i] != ']' || first)) {
        first = false
        i = when {
            pattern.startsWith("[:", i) && pattern.indexOf(":]", i + 2) >= 0 -> pattern.indexOf(":]", i + 2) + 2
            pattern[i] == '\\' -> escapeEnd(pattern, i)
            else -> i + 1
        }
        if (i < 0) return -1
    }
    return if (i < pattern.length) i + 1 else -1
}
