package rego4k.yaml.encoding

import rego4k.optins.Rego4kVolatile

/**
 * The styles in which the emitter can write a scalar, as libyaml's `yaml_emitter_analyze_scalar` finds them
 * from the characters of the scalar. The emitter writes collections in block style, so this has no flow styles.
 */
@Rego4kVolatile class ScalarAnalysis(value: String) {
    val multiline: Boolean
    val plainAllowed: Boolean
    val singleQuotedAllowed: Boolean
    val blockAllowed: Boolean

    init {
        val chars = value.codePoints().toArray()
        var indicators = value.startsWith("---") || value.startsWith("...")
        var lineBreaks = false
        var specialCharacters = false
        var tabs = false
        var spaceAfterBreak = false
        var breakAfterSpace = false
        var precededByWhitespace = true
        var previousSpace = false
        var previousBreak = false
        for ((i, c) in chars.withIndex()) {
            val followedByWhitespace = i + 1 >= chars.size || isBlank(chars[i + 1])
            if (i == 0) {
                when (c.toChar()) {
                    '#', ',', '[', ']', '{', '}', '&', '*', '!', '|', '>', '\'', '"', '%', '@', '`' -> indicators = true
                    '?', ':', '-' -> if (followedByWhitespace) indicators = true
                }
            } else if (c == ':'.code && followedByWhitespace || c == '#'.code && precededByWhitespace) {
                indicators = true
            }
            if (c == '\t'.code) tabs = true else if (!isPrintable(c)) specialCharacters = true
            when {
                c == ' '.code -> {
                    if (previousBreak) spaceAfterBreak = true
                    previousSpace = true
                    previousBreak = false
                }
                isBreak(c) -> {
                    lineBreaks = true
                    if (previousSpace) breakAfterSpace = true
                    previousSpace = false
                    previousBreak = true
                }
                else -> {
                    previousSpace = false
                    previousBreak = false
                }
            }
            precededByWhitespace = isBlank(c) || isBreak(c)
        }
        val leadingOrTrailing = chars.isNotEmpty() && (chars.first() == ' '.code || isBreak(chars.first()) || chars.last() == ' '.code || isBreak(chars.last()))
        multiline = lineBreaks
        plainAllowed = !(leadingOrTrailing || spaceAfterBreak || breakAfterSpace || tabs || specialCharacters || lineBreaks || indicators)
        singleQuotedAllowed = !(spaceAfterBreak || breakAfterSpace || tabs || specialCharacters)
        blockAllowed = chars.isNotEmpty() && !(chars.last() == ' '.code || breakAfterSpace || specialCharacters)
    }
}

@Rego4kVolatile fun isBreak(c: Int) = c == '\r'.code || c == '\n'.code || c == 0x85 || c == 0x2028 || c == 0x2029

private fun isBlank(c: Int) = c == ' '.code || c == '\t'.code

/** libyaml's printable characters: LF, ASCII, and U+00A0 to U+FFFD without U+FEFF. */
@Rego4kVolatile fun isPrintable(c: Int) = c == 0x0A || c in 0x20..0x7E || c in 0xA0..0xD7FF || c in 0xE000..0xFFFD && c != 0xFEFF
