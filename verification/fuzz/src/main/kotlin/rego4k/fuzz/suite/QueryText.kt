package rego4k.fuzz.suite

/**
 * Divides a query into its expressions. An expression ends at a `;` or a line break outside brackets,
 * strings and comments. The function does not parse the Rego. Thus it can divide an expression that continues
 * on the next line, for example after an operator. Then both engines give a parse error, and they agree.
 */
fun expressions(query: String): List<String> {
    val result = mutableListOf<String>()
    val current = StringBuilder()
    var depth = 0
    var i = 0
    while (i < query.length) {
        val c = query[i]
        when {
            c == '"' || c == '`' -> {
                val end = stringEnd(query, i)
                current.append(query, i, end)
                i = end
                continue
            }
            c == '#' -> while (i < query.length && query[i] != '\n') i++
            c in "([{" -> { depth++; current.append(c) }
            c in ")]}" -> { depth--; current.append(c) }
            depth == 0 && (c == ';' || c == '\n') -> { result += current.toString(); current.clear() }
            else -> current.append(c)
        }
        i++
    }
    result += current.toString()
    return result.map { it.trim() }.filter { it.isNotEmpty() }
}

/**
 * Returns `b = a` for an expression `a = b` with one `=` outside brackets and strings.
 * Returns null for other expressions, and for expressions with a keyword (`with`, `some`, `not`, `every`).
 */
fun swapped(expression: String): String? {
    if (Regex("\\b(with|some|not|every)\\b").containsMatchIn(expression)) return null
    val positions = mutableListOf<Int>()
    var depth = 0
    var i = 0
    while (i < expression.length) {
        val c = expression[i]
        when {
            c == '"' || c == '`' -> { i = stringEnd(expression, i); continue }
            c in "([{" -> depth++
            c in ")]}" -> depth--
            depth == 0 && c == '=' && expression.getOrNull(i - 1) !in OPERATOR_CHARS && expression.getOrNull(i + 1) != '=' -> positions += i
        }
        i++
    }
    val at = positions.singleOrNull() ?: return null
    return expression.substring(at + 1).trim() + " = " + expression.substring(0, at).trim()
}

private val OPERATOR_CHARS = setOf('=', ':', '!', '<', '>')

/** Returns the index after the string literal that starts at [start]. */
private fun stringEnd(text: String, start: Int): Int {
    val quote = text[start]
    var i = start + 1
    while (i < text.length && text[i] != quote) i += if (quote == '"' && text[i] == '\\') 2 else 1
    return minOf(i + 1, text.length)
}
