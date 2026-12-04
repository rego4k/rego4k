package rego4k.yaml.nodes

import rego4k.optins.Rego4kVolatile

/**
 * The values of the scalars of the YAML text [text] (its code points), as libyaml reads them. This is a port of the
 * loops of `yaml_parser_scan_plain_scalar`, `yaml_parser_scan_flow_scalar` and `yaml_parser_scan_block_scalar` in
 * go-yaml's `scannerc.go`. snakeyaml finds the scalars, and this class gives their values.
 *
 * libyaml follows YAML 1.1, where U+2028 (LS) and U+2029 (PS) are line breaks. snakeyaml follows YAML 1.2, where they
 * are not. libyaml keeps an LS or a PS in the value, and it folds only a line feed, a carriage return or a NEL into a
 * space. For example, the plain scalar `a`, LS, `b` has the value `a`, LS, `b`, and `a`, LF, `b` has the value `a b`.
 *
 * The value of a scalar is the same in libyaml and snakeyaml if the text has no LS or PS. Positions are indexes of
 * code points, as in snakeyaml's marks.
 */
@Rego4kVolatile class LibyamlScalars(private val text: IntArray) {
    /** The value of the plain scalar from [start] to [end]. snakeyaml finds the end. */
    fun plain(start: Int, end: Int): String {
        val joiner = Joiner()
        var pos = start
        while (pos < end) {
            val c = text[pos]
            if (isBlank(c) || isBreak(c)) {
                pos = joiner.consumeBlanks(pos)
            } else {
                joiner.join()
                joiner.value.appendCodePoint(c)
                pos++
            }
        }
        return joiner.value.toString()
    }

    /** The value of the single-quoted or the double-quoted scalar whose quote is at [start]. */
    fun quoted(start: Int, single: Boolean, line: Int): String {
        val joiner = Joiner()
        val s = joiner.value
        var pos = start + 1
        while (true) {
            var escapedBreak = false
            while (!isBlankZ(at(pos))) {
                val c = at(pos)
                if (single && c == '\''.code && at(pos + 1) == '\''.code) {
                    s.append('\'')
                    pos += 2
                } else if (single && c == '\''.code || !single && c == '"'.code) {
                    break
                } else if (!single && c == '\\'.code && isBreak(at(pos + 1))) {
                    pos = skipLine(pos + 1)
                    escapedBreak = true
                    break
                } else if (!single && c == '\\'.code) {
                    pos = escape(pos, s) { problem -> scannerError(problem, start, line, pos) }
                } else {
                    s.appendCodePoint(c)
                    pos++
                }
            }
            if (at(pos) == (if (single) '\''.code else '"'.code)) return s.toString()
            pos = joiner.consumeBlanks(pos, escapedBreak)
            joiner.join()
        }
    }

    /**
     * The value of the literal or folded block scalar whose indicator is at [start]. [parentIndent] is the indentation
     * of the block collection that holds the scalar, or -1 at the top of a document.
     */
    fun block(start: Int, literal: Boolean, parentIndent: Int, line: Int): String {
        var pos = start + 1
        fun chompingAt() = when (at(pos)) { '+'.code -> 1; '-'.code -> -1; else -> 0 }
        var chomping = chompingAt()
        if (chomping != 0) pos++
        val increment = if (at(pos) in '1'.code..'9'.code) at(pos++) - '0'.code else 0
        if (chomping == 0) {
            chomping = chompingAt()
            if (chomping != 0) pos++
        }
        while (isBlank(at(pos))) pos++
        if (at(pos) == '#'.code) while (!isBreakZ(at(pos))) pos++
        if (isBreak(at(pos))) pos = skipLine(pos)

        val scanner = BlockBreaks(start, pos, if (increment > 0) maxOf(parentIndent, 0) + increment else 0, parentIndent, line)
        val s = StringBuilder()
        val leadingBreak = StringBuilder()
        scanner.scan()
        var leadingBlank = false
        while (scanner.column == scanner.indent && at(scanner.pos) != 0) {
            val trailingBlank = isBlank(at(scanner.pos))
            if (!literal && !leadingBlank && !trailingBlank && leadingBreak.startsWith("\n")) {
                if (scanner.breaks.isEmpty()) s.append(' ')
            } else {
                s.append(leadingBreak)
            }
            leadingBreak.clear()
            s.append(scanner.breaks)
            scanner.breaks.clear()
            leadingBlank = isBlank(at(scanner.pos))
            while (!isBreakZ(at(scanner.pos))) s.appendCodePoint(text[scanner.pos++])
            scanner.pos = readLine(scanner.pos, leadingBreak)
            scanner.column = 0
            scanner.scan()
        }
        if (chomping != -1) s.append(leadingBreak)
        if (chomping == 1) s.append(scanner.breaks)
        return s.toString()
    }

    /** `yaml_parser_scan_block_scalar_breaks`: the indentation and the empty lines of a block scalar. */
    private inner class BlockBreaks(private val start: Int, var pos: Int, var indent: Int, private val parentIndent: Int, private val line: Int) {
        var column = 0
        val breaks = StringBuilder()

        fun scan() {
            var maxIndent = 0
            while (true) {
                while ((indent == 0 || column < indent) && at(pos) == ' '.code) {
                    pos++
                    column++
                }
                if (column > maxIndent) maxIndent = column
                if ((indent == 0 || column < indent) && at(pos) == '\t'.code) {
                    throw scannerError("found a tab character where an indentation space is expected", start, line, pos)
                }
                if (!isBreak(at(pos))) break
                pos = readLine(pos, breaks)
                column = 0
            }
            if (indent == 0) indent = maxOf(maxIndent, parentIndent + 1, 1)
        }
    }

    /** The blanks and the line breaks between two parts of a plain or a quoted scalar, and how libyaml joins the parts. */
    private inner class Joiner {
        val value = StringBuilder()
        private val whitespaces = StringBuilder()
        private val leadingBreak = StringBuilder()
        private val trailingBreaks = StringBuilder()
        private var leadingBlanks = false

        /** Consumes the blanks and line breaks at [start], and gives the position after them. */
        fun consumeBlanks(start: Int, afterEscapedBreak: Boolean = false): Int {
            if (afterEscapedBreak) leadingBlanks = true
            var pos = start
            while (isBlank(at(pos)) || isBreak(at(pos))) {
                if (isBlank(at(pos))) {
                    if (!leadingBlanks) whitespaces.appendCodePoint(at(pos))
                    pos++
                } else if (!leadingBlanks) {
                    whitespaces.clear()
                    pos = readLine(pos, leadingBreak)
                    leadingBlanks = true
                } else {
                    pos = readLine(pos, trailingBreaks)
                }
            }
            return pos
        }

        /** Adds the consumed blanks and line breaks to the value: libyaml folds a single line feed into a space. */
        fun join() {
            if (leadingBlanks) {
                if (leadingBreak.startsWith("\n")) {
                    value.append(if (trailingBreaks.isEmpty()) " " else trailingBreaks)
                } else {
                    value.append(leadingBreak).append(trailingBreaks)
                }
                leadingBreak.clear()
                trailingBreaks.clear()
                leadingBlanks = false
            } else {
                value.append(whitespaces)
                whitespaces.clear()
            }
        }
    }

    /** Adds the character of the escape sequence at [pos] to [s], and gives the position after the sequence. */
    private fun escape(pos: Int, s: StringBuilder, error: (String) -> Exception): Int {
        val simple = ESCAPES[at(pos + 1)]
        if (simple != null) {
            s.append(simple)
            return pos + 2
        }
        val length = when (at(pos + 1)) { 'x'.code -> 2; 'u'.code -> 4; 'U'.code -> 8; else -> throw error("found unknown escape character") }
        val digits = (pos + 2 until pos + 2 + length).map { c -> at(c).let { if (it < 128) HEX_DIGITS.indexOf(it.toChar().lowercaseChar()) else -1 } }
        if (digits.any { it < 0 }) throw error("did not find expected hexdecimal number")
        val value = digits.fold(0L) { v, d -> (v shl 4) + d }
        if (value in 0xD800L..0xDFFFL || value > 0x10FFFFL) throw error("found invalid Unicode character escape code")
        s.appendCodePoint(value.toInt())
        return pos + 2 + length
    }

    /**
     * The error of the scanner for the scalar at [start] on the line [line]. As in libyaml, the error has the line of
     * the scalar, and the line of the problem at [pos].
     */
    private fun scannerError(problem: String, start: Int, line: Int, pos: Int): Exception {
        val breaks = (start until pos).count { isBreak(text[it]) && !(text[it] == '\r'.code && at(it + 1) == '\n'.code) }
        return parseError(problem, line, line + breaks, scanner = true)
    }

    /** Copies the line break at [pos] to [s] as libyaml does (`read_line`), and gives the position after it. */
    private fun readLine(pos: Int, s: StringBuilder): Int = when {
        at(pos) == '\r'.code && at(pos + 1) == '\n'.code -> s.append('\n').let { pos + 2 }
        at(pos) == LS || at(pos) == PS -> s.appendCodePoint(at(pos)).let { pos + 1 }
        isBreak(at(pos)) -> s.append('\n').let { pos + 1 }
        else -> pos
    }

    private fun skipLine(pos: Int) = readLine(pos, StringBuilder())

    /** The code point at [pos], or 0 after the end of the text, as in libyaml's buffer. */
    private fun at(pos: Int) = if (pos < text.size) text[pos] else 0

    private fun isBlank(c: Int) = c == ' '.code || c == '\t'.code
    private fun isBreak(c: Int) = c == '\r'.code || c == '\n'.code || c == NEL || c == LS || c == PS
    private fun isBreakZ(c: Int) = isBreak(c) || c == 0
    private fun isBlankZ(c: Int) = isBlank(c) || isBreakZ(c)

    private companion object {
        const val NEL = 0x85
        const val LS = 0x2028
        const val PS = 0x2029
        const val HEX_DIGITS = "0123456789abcdef"

        /** The escape sequences of one character after `\` in a double-quoted scalar of libyaml. */
        val ESCAPES = mapOf(
            '0' to "\u0000", 'a' to "\u0007", 'b' to "\b", 't' to "\t", '\t' to "\t", 'n' to "\n", 'v' to "\u000B",
            'f' to "\u000C", 'r' to "\r", 'e' to "\u001B", ' ' to " ", '"' to "\"", '\'' to "'", '\\' to "\\",
            'N' to "\u0085", '_' to " ", 'L' to " ", 'P' to " ",
        ).mapKeys { it.key.code }
    }
}
