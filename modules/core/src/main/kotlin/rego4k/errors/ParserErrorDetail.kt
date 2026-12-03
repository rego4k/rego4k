package rego4k.errors

/**
 * The line of a parse error, as OPA's `ParserErrorDetail` gives it: the [line] of the source with the error, and the
 * index [idx] of the byte of the error in the line. OPA's JSON of an error has these two members.
 */
data class ParserErrorDetail(val line: String, val idx: Int) {
    /**
     * The details of the error, as OPA prints them: the line without its tabs at the start, and a `^` below the error.
     * The index counts the UTF-8 bytes of the line, without the tabs at the start of the line.
     */
    val lines: String get() {
        val text = line.trimStart('\t')
        return "\t$text\n\t" + " ".repeat(maxOf(idx - (line.length - text.length), 0)) + "^"
    }
}
