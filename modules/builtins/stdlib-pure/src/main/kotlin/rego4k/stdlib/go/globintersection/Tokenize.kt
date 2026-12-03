package rego4k.stdlib.go.globintersection

import java.util.BitSet
import rego4k.optins.Rego4kVolatile

/** An input that is not a valid glob, with the message of glob-intersection. */
@Rego4kVolatile class GlobError(message: String) : Exception(message)

/**
 * The tokenizer of glob-intersection v0.2.0 (`tokenize.go`). It reads the runes of [input] (code points) and gives
 * the tokens of each glob.
 *
 * glob-intersection makes its error message with `fmt.Errorf` and the input as a part of the format. Thus Go reads a
 * `%` in an invalid input as a verb. This port writes the input as it is.
 */
@Rego4kVolatile class Tokenizer(private val input: IntArray) {
    /** A rune at a position of the input, with the position of the next rune. A backslash escapes the rune after it. */
    private class Rune(val next: Int, val value: Int, val escaped: Boolean)

    private fun invalid(index: Int, message: String): Nothing =
        throw GlobError("input:${String(input, 0, input.size)}, pos:$index, $message: the input provided is invalid")

    /** `nextRune`: the rune at [index], or null at the end of the input. */
    private fun nextRune(index: Int): Rune? = when {
        index >= input.size -> null
        input[index] != '\\'.code -> Rune(index + 1, input[index], false)
        index < input.size - 1 -> Rune(index + 2, input[index + 1], true)
        else -> invalid(index, "input ends with a \\ (escape) character")
    }

    /** `Tokenize`. */
    fun tokens(): List<Token> {
        val tokens = ArrayList<Token>()
        var index = 0
        while (true) {
            val (next, token) = nextToken(index) ?: return tokens
            tokens += token
            index = next
        }
    }

    /** `nextToken`: the token at [index] and the position after it, or null at the end of the input. */
    private fun nextToken(index: Int): Pair<Int, Token>? {
        val rune = nextRune(index) ?: return null
        var next = rune.next
        val token = when {
            rune.escaped -> Token.Character(rune.value)
            rune.value == '.'.code -> Token.Dot()
            rune.value == ']'.code -> invalid(next, "set-close ']' with no preceding '['")
            rune.value == '['.code -> nextTokenSet(next).also { next = it.first }.second
            rune.value == '+'.code || rune.value == '*'.code ->
                invalid(next, "flag '${Character.toString(rune.value)}' must be preceded by a non-flag")
            else -> Token.Character(rune.value)
        }
        val flag = nextRune(next)?.takeUnless { it.escaped }?.let { flagOf(it.value) }
        if (flag != null) {
            token.flag = flag
            next++
        }
        return next to token
    }

    private fun flagOf(rune: Int): Flag? = when (rune) {
        '+'.code -> Flag.PLUS
        '*'.code -> Flag.STAR
        else -> null
    }

    /** `nextTokenSet`: the set that starts after the `[` at [index - 1], and the position after its `]`. */
    private fun nextTokenSet(index: Int): Pair<Int, Token> {
        val runes = BitSet()
        var prev = 0
        var prevExists = false
        var next = index
        while (true) {
            val rune = nextRune(next) ?: invalid(next, "found [ without matching ]")
            next = rune.next
            when {
                rune.escaped -> {
                    runes.set(rune.value)
                    prev = rune.value
                    prevExists = true
                }
                rune.value == ']'.code -> return next to Token.Set(runes)
                rune.value == '-'.code -> {
                    if (!prevExists) invalid(next, "range character '-' must be preceded by a Unicode character")
                    if (next >= input.size - 1) invalid(next, "range character '-' must be followed by a Unicode character")
                    val end = nextRune(next)!!
                    next = end.next
                    if (!end.escaped && (end.value == ']'.code || end.value == '-'.code)) {
                        invalid(next, "range character '-' cannot be followed by a special symbol")
                    }
                    if (end.value < prev) {
                        invalid(next, "range is out of order: '${Character.toString(end.value)}' comes before '${Character.toString(prev)}' in Unicode")
                    }
                    runes.set(prev, end.value + 1)
                    prevExists = false
                }
                else -> {
                    runes.set(rune.value)
                    prev = rune.value
                    prevExists = true
                }
            }
        }
    }
}
