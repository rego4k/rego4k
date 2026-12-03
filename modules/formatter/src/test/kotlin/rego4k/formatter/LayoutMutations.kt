package rego4k.formatter

import kotlin.random.Random

/**
 * Changes the layout of a module, but not its tokens, so that the formatter must handle many layouts. Each mutation
 * does one of these changes at random places:
 * - it changes the whitespace between two tokens,
 * - it adds a blank line, a comment at the end of a line, or a comment line,
 * - it adds a line break after `,`, `(`, `[`, `{` and `;`, and before an operator or a keyword that continues an
 *   expression, sometimes with a comment line.
 *
 * Some mutations give a module that does not parse, for example a line break that ends an expression. The same [random]
 * gives the same mutations.
 */
fun mutateLayout(text: String, random: Random): String {
    val tokens = TOKEN.findAll(text).map { it.value }.toList()
    val mode = random.nextInt(6)
    return buildString {
        tokens.forEachIndexed { i, t ->
            val next = tokens.getOrNull(i + 1).orEmpty()
            if (t.isBlank() && t != "\n" && mode == 0 && random.nextDouble() < 0.3) {
                append(" ".repeat(random.nextInt(1, 3)))
                return@forEachIndexed
            }
            if (t == "\n") {
                when {
                    mode == 1 && random.nextDouble() < 0.2 -> append("\n")
                    mode == 2 && random.nextDouble() < 0.3 -> append(" # c$i")
                    mode == 3 && random.nextDouble() < 0.2 -> append("\n# line $i")
                }
            }
            append(t)
            if (mode >= 4 && (t in OPENERS || next in CONTINUATIONS) && random.nextDouble() < 0.25) {
                append(if (random.nextBoolean()) "\n\t" else "\n  ")
                if (mode == 5 && random.nextDouble() < 0.3) append("# x\n ")
            }
        }
    }
}

/** The tokens of Rego, roughly: strings, comments, names, numbers, operators, line breaks and other whitespace. */
private val TOKEN = Regex(
    """"(?:[^"\\\n]|\\.)*+"|`[^`]*+`|#[^\n]*|[A-Za-z_][A-Za-z0-9_]*|\d+(?:\.\d+)?(?:[eE][-+]?\d+)?|:=|==|!=|<=|>=|\n|[ \t\r]+|.""",
)

private val OPENERS = setOf(",", "(", "[", "{", ";")

private val CONTINUATIONS = setOf(
    "+", "-", "*", "/", "%", "&", "|", "==", "!=", "<", "<=", ">", ">=", ":=", "=", "in", "contains", "else", "with", "as", "and", "or",
)
