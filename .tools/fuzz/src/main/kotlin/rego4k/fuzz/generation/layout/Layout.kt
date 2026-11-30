package rego4k.fuzz.generation.layout

import kotlin.random.Random

/**
 * Writes Rego [text] again with line breaks where OPA continues an expression on the next line:
 * - before a binary operator, `:=`, `=` and `|`,
 * - before the keywords `in`, `contains`, `else`, `with` and `as`,
 * - after `,`, `(`, `[` and `{`.
 *
 * Each such place gets a line break with a probability of one half. The new line has an indentation, and sometimes a
 * comment line comes before it. OPA does not permit a line break in other places, for example between a function name
 * and `(`. The [text] must be one rule or one body. The same text always gets the same layout.
 */
fun layout(text: String): String {
    val random = Random(text.hashCode())
    val tokens = tokens(text)
    return tokens.withIndex().joinToString("") { (i, token) ->
        val breaks = i > 0 && continues(tokens[i - 1].text, token.text, tokens.getOrNull(i + 1)?.text) && random.nextBoolean()
        (if (breaks) lineBreak(random) else token.space) + token.text
    }
}

/** True if OPA continues an expression across a line break between [before] and [token]. [after] is the next token. */
private fun continues(before: String, token: String, after: String?) =
    before in OPENERS || (token in OPERATORS && endsTerm(before)) || (token in BREAK_KEYWORDS && before != "." && after != "(")

/**
 * True if [token] can be the last token of a term: a name, a number, a string or a closing bracket.
 * Thus a `-` after it is a subtraction, not the sign of a number.
 */
private fun endsTerm(token: String) = token !in KEYWORDS && (token[0].isLetterOrDigit() || token[0] in "_\"`$)]}")

/** A line break with an indentation. Sometimes a comment line comes before the new line. */
private fun lineBreak(random: Random): String {
    val indent = if (random.nextInt(5) == 0) "\t" else " ".repeat(random.nextInt(5))
    return (if (random.nextInt(10) == 0) "\n$indent# a comment" else "") + "\n$indent"
}

private val OPENERS = setOf(",", "(", "[", "{")

private val OPERATORS = setOf("+", "-", "*", "/", "%", "&", "|", "==", "!=", "<", "<=", ">", ">=", ":=", "=")

/** The keywords before which a line break can come. `contains` before `(` is a call of the builtin. */
private val BREAK_KEYWORDS = setOf("in", "contains", "else", "with", "as")

private val KEYWORDS = BREAK_KEYWORDS + setOf("default", "every", "if", "import", "not", "package", "some")
