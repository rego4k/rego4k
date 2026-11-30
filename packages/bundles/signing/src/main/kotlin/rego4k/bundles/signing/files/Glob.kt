package rego4k.bundles.signing.files


/**
 * A pattern for `exclude_files`, with the syntax of Go's `filepath.Match`:
 * - `*` matches any sequence of characters except `/`.
 * - `?` matches one character except `/`.
 * - `[abc]`, `[a-z]` and `[^a-z]` match one character of a class.
 * - `\` makes the next character literal.
 *
 * ```
 * Glob("*.wasm").matches("policy.wasm")          // true
 * Glob("*.wasm").matches("lib/policy.wasm")      // false: `*` does not match `/`
 * ```
 */
class Glob(private val pattern: String) {
    fun matches(path: String): Boolean = match(0, 0, path)

    private fun match(p: Int, s: Int, path: String): Boolean {
        if (p == pattern.length) return s == path.length
        return when (pattern[p]) {
            '*' -> (s..path.length).takeWhile { it == s || path[it - 1] != '/' }.any { match(p + 1, it, path) }
            '?' -> s < path.length && path[s] != '/' && match(p + 1, s + 1, path)
            '[' -> {
                val end = classEnd(p)
                s < path.length && path[s] != '/' && inClass(pattern.substring(p + 1, end), path[s]) && match(end + 1, s + 1, path)
            }
            '\\' -> p + 1 < pattern.length && s < path.length && path[s] == pattern[p + 1] && match(p + 2, s + 1, path)
            else -> s < path.length && path[s] == pattern[p] && match(p + 1, s + 1, path)
        }
    }

    /** The index of the `]` that ends the class that starts at [open]. */
    private fun classEnd(open: Int): Int {
        var i = open + 1
        if (i < pattern.length && pattern[i] == '^') i++
        while (i < pattern.length && pattern[i] != ']') i += if (pattern[i] == '\\') 2 else 1
        require(i < pattern.length) { "syntax error in pattern: $pattern" }
        return i
    }

    private fun inClass(body: String, c: Char): Boolean {
        val negated = body.startsWith('^')
        var i = if (negated) 1 else 0
        var found = false
        while (i < body.length) {
            val lo = if (body[i] == '\\') body[++i] else body[i]
            i++
            val hi = if (i + 1 < body.length && body[i] == '-') { i++; (if (body[i] == '\\') body[++i] else body[i]).also { i++ } } else lo
            if (c in lo..hi) found = true
        }
        return found != negated
    }
}
