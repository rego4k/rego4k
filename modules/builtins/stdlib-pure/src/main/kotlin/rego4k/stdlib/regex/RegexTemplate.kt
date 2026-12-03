package rego4k.stdlib.regex

import rego4k.builtins.BuiltinException
import rego4k.stdlib.go.GoFmt
import rego4k.optins.Rego4kVolatile

/**
 * The pattern of a template of `regex.template_match` (`regex_template.go` in OPA). The text between the delimiters
 * is a regex, and the text outside them is literal. For example, `urn:{[a-z]+}` gives `^urn:([a-z]+)$`.
 */
@Rego4kVolatile object RegexTemplate {
    /** The pattern of [template]. It compiles each regex in [template] with [regexes], so that an invalid regex has its own error. */
    fun pattern(regexes: RegexCache, template: String, start: Char, end: Char): String {
        val pattern = StringBuilder("^")
        var literalStart = 0
        for (range in delimitedRanges(template, start, end)) {
            val regex = template.substring(range.first + 1, range.last)
            regexes.compile("^$regex$")
            pattern.append(quoteMeta(template.substring(literalStart, range.first))).append('(').append(regex).append(')')
            literalStart = range.last + 1
        }
        return pattern.append(quoteMeta(template.substring(literalStart))).append('$').toString()
    }

    /** The ranges from each outer [start] delimiter to its [end] delimiter. Delimiters can nest, as in `{a{1,2}}`. */
    private fun delimitedRanges(template: String, start: Char, end: Char): List<IntRange> {
        val ranges = ArrayList<IntRange>()
        var level = 0
        var rangeStart = 0
        for ((i, c) in template.withIndex()) {
            if (c == start) {
                if (++level == 1) rangeStart = i
            } else if (c == end) {
                if (--level == 0) ranges += rangeStart..i
                else if (level < 0) unbalanced(template)
            }
        }
        if (level != 0) unbalanced(template)
        return ranges
    }

    private fun unbalanced(template: String): Nothing = throw BuiltinException("unbalanced braces in ${GoFmt.goQuote(template)}")
}
