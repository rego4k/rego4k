package rego4k.stdlib.regex

import java.io.ByteArrayOutputStream
import rego4k.builtins.BuiltinException
import rego4k.stdlib.go.GoStrconv
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/**
 * The pattern of a template of `regex.template_match` (`regex_template.go` in OPA). The text between the delimiters
 * is a regex, and the text outside them is literal. For example, `urn:{[a-z]+}` gives `^urn:([a-z]+)$`.
 *
 * As in OPA, the template and the delimiters are bytes. Thus a byte that is not UTF-8 can be a delimiter, and it stays
 * in the pattern, where Go's `regexp` rejects it.
 */
@Rego4kVolatile object RegexTemplate {
    /** The pattern of [template]. It compiles each regex in [template] with [regexes], so that an invalid regex has its own error. */
    fun pattern(regexes: RegexCache, template: Str, start: Byte, end: Byte): Str {
        val bytes = template.bytes()
        val pattern = ByteArrayOutputStream().apply { write('^'.code) }
        var literalStart = 0
        for (range in delimitedRanges(bytes, start, end, template)) {
            val regex = bytes.copyOfRange(range.first + 1, range.last)
            regexes.compile(Str(byteArrayOf('^'.code.toByte()) + regex + '$'.code.toByte()))
            pattern.write(quoteMeta(bytes.copyOfRange(literalStart, range.first)))
            pattern.write('('.code)
            pattern.write(regex)
            pattern.write(')'.code)
            literalStart = range.last + 1
        }
        pattern.write(quoteMeta(bytes.copyOfRange(literalStart, bytes.size)))
        pattern.write('$'.code)
        return Str(pattern.toByteArray())
    }

    /** The ranges from each outer [start] delimiter to its [end] delimiter. Delimiters can nest, as in `{a{1,2}}`. */
    private fun delimitedRanges(bytes: ByteArray, start: Byte, end: Byte, template: Str): List<IntRange> {
        val ranges = ArrayList<IntRange>()
        var level = 0
        var rangeStart = 0
        for ((i, b) in bytes.withIndex()) {
            if (b == start) {
                if (++level == 1) rangeStart = i
            } else if (b == end) {
                if (--level == 0) ranges += rangeStart..i
                else if (level < 0) unbalanced(template)
            }
        }
        if (level != 0) unbalanced(template)
        return ranges
    }

    private fun unbalanced(template: Str): Nothing = throw BuiltinException("unbalanced braces in ${GoStrconv.quote(template.bytes())}")
}
