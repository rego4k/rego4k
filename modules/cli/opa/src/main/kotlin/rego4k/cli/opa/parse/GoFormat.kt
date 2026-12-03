package rego4k.cli.opa.parse

/**
 * Go's `fmt.Sprintf` of a format with no arguments. OPA's `ast.Pretty` uses the text of a node as the format, so each
 * verb in the text has no argument:
 * - `%%` becomes `%`.
 * - A verb, with its flags, its width and its precision, becomes `%!<verb>(MISSING)`, for example `%5.2f` becomes `%!f(MISSING)`.
 * - A `%` at the end becomes `%!(NOVERB)`.
 */
object GoFormat {
    fun withoutArgs(format: String): String = buildString {
        var i = 0
        while (i < format.length) {
            val c = format[i++]
            if (c != '%') {
                append(c)
                continue
            }
            while (i < format.length && format[i] in "+-# 0") i++
            while (i < format.length && (format[i].isDigit() || format[i] == '.')) i++
            when {
                i >= format.length -> append("%!(NOVERB)")
                format[i] == '%' -> append('%').also { i++ }
                else -> {
                    val verb = format.codePointAt(i)
                    append("%!").appendCodePoint(verb).append("(MISSING)")
                    i += Character.charCount(verb)
                }
            }
        }
    }
}
