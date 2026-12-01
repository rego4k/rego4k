package rego4k.stdlib.graphql.parser

import rego4k.stdlib.codepoints.cps
import rego4k.stdlib.codepoints.str
import rego4k.stdlib.graphql.ast.Position
import rego4k.stdlib.graphql.ast.Source
import rego4k.stdlib.graphql.parser.TokenKind as K

/** The lexer of gqlparser. It gives the tokens of a GraphQL text, with the positions of gqlparser. */
internal class Lexer(private val source: Source) {
    private val s = source.input.cps()
    private var i = 0
    private var line = 1
    private var lineStart = 0

    private fun position(column: Int = i - lineStart + 1) = Position(line, column, source)
    private fun newline() { line++; lineStart = i }
    private fun invalid() = Token(K.Invalid, "", position())

    fun next(): Token {
        // Skip the ignored tokens.
        while (i < s.size) {
            when (s[i]) {
                ' '.code, '\t'.code, ','.code, 0xFEFF -> i++
                '\n'.code -> { i++; newline() }
                '\r'.code -> { i++; if (i < s.size && s[i] == '\n'.code) i++; newline() }
                '#'.code -> while (i < s.size && s[i] != '\n'.code && s[i] != '\r'.code) i++
                else -> break
            }
        }
        val start = position()
        if (i >= s.size) return Token(K.EOF, "", start)
        val c = s[i]
        fun punct(k: K, n: Int = 1): Token { i += n; return Token(k, "", start) }
        return when (c) {
            '!'.code -> punct(K.Bang); '$'.code -> punct(K.Dollar); '&'.code -> punct(K.Amp)
            '('.code -> punct(K.ParenL); ')'.code -> punct(K.ParenR); ':'.code -> punct(K.Colon)
            '='.code -> punct(K.Equals); '@'.code -> punct(K.At); '['.code -> punct(K.BracketL)
            ']'.code -> punct(K.BracketR); '{'.code -> punct(K.BraceL); '}'.code -> punct(K.BraceR)
            '|'.code -> punct(K.Pipe)
            '.'.code -> if (i + 2 < s.size && s[i + 1] == '.'.code && s[i + 2] == '.'.code) punct(K.Spread, 3) else Token(K.Invalid, "", start)
            '"'.code -> if (i + 2 < s.size && s[i + 1] == '"'.code && s[i + 2] == '"'.code) blockString(start) else string(start)
            else -> when {
                isNameStart(c) -> {
                    val st = i
                    while (i < s.size && (isNameStart(s[i]) || s[i] in '0'.code..'9'.code)) i++
                    Token(K.Name, s.str(st, i), start)
                }
                c == '-'.code || c in '0'.code..'9'.code -> number(start)
                else -> Token(K.Invalid, "", start)
            }
        }
    }

    private fun isNameStart(c: Int) = c == '_'.code || c in 'a'.code..'z'.code || c in 'A'.code..'Z'.code

    private fun digits(): Boolean { val st = i; while (i < s.size && s[i] in '0'.code..'9'.code) i++; return i > st }

    private fun number(start: Position): Token {
        val st = i
        var float = false
        if (s[i] == '-'.code) i++
        if (i < s.size && s[i] == '0'.code) { i++; if (i < s.size && s[i] in '0'.code..'9'.code) return invalid() }
        else if (!digits()) return invalid()
        if (i < s.size && s[i] == '.'.code) { float = true; i++; if (!digits()) return invalid() }
        if (i < s.size && (s[i] == 'e'.code || s[i] == 'E'.code)) {
            float = true; i++
            if (i < s.size && (s[i] == '+'.code || s[i] == '-'.code)) i++
            if (!digits()) return invalid()
        }
        if (i < s.size && (s[i] == '.'.code || isNameStart(s[i]))) return invalid()
        return Token(if (float) K.Float else K.Int, s.str(st, i), start)
    }

    private fun string(start: Position): Token {
        i++
        val sb = StringBuilder()
        while (i < s.size) {
            val c = s[i]
            // gqlparser puts the position of a string token at its content, after the opening quote.
            if (c == '"'.code) { i++; return Token(K.Str, sb.toString(), Position(start.line, start.column + 1, source)) }
            if (c == '\n'.code || c == '\r'.code) break
            if (c == '\\'.code) {
                i++
                if (i >= s.size) break
                when (s[i]) {
                    '"'.code -> sb.append('"'); '\\'.code -> sb.append('\\'); '/'.code -> sb.append('/')
                    'b'.code -> sb.append('\b'); 'f'.code -> sb.append('\u000c'); 'n'.code -> sb.append('\n')
                    'r'.code -> sb.append('\r'); 't'.code -> sb.append('\t')
                    'u'.code -> {
                        if (i + 4 >= s.size) return invalid()
                        val v = s.str(i + 1, i + 5).toIntOrNull(16) ?: return invalid()
                        sb.append(v.toChar()); i += 4
                    }
                    else -> return invalid()
                }
                i++
                continue
            }
            sb.appendCodePoint(c); i++
        }
        return invalid()
    }

    private fun blockString(start: Position): Token {
        i += 3
        val sb = StringBuilder()
        while (i < s.size) {
            if (i + 2 < s.size && s[i] == '"'.code && s[i + 1] == '"'.code && s[i + 2] == '"'.code) {
                i += 3
                return Token(K.Block, blockValue(sb.toString()), Position(start.line, start.column + 3, source))
            }
            if (i + 3 < s.size && s[i] == '\\'.code && s[i + 1] == '"'.code && s[i + 2] == '"'.code && s[i + 3] == '"'.code) {
                sb.append("\"\"\""); i += 4; continue
            }
            val c = s[i]
            sb.appendCodePoint(c); i++
            if (c == '\n'.code) newline()
            else if (c == '\r'.code) { if (i < s.size && s[i] == '\n'.code) { sb.append('\n'); i++ }; newline() }
        }
        return invalid()
    }

    private fun blockValue(raw: String): String {
        val lines = raw.split(Regex("\r\n|\n|\r")).toMutableList()
        var common: Int? = null
        for (ln in lines.drop(1)) {
            val indent = ln.takeWhile { it == ' ' || it == '\t' }.length
            if (indent < ln.length && (common == null || indent < common)) common = indent
        }
        if (common != null) for (k in 1 until lines.size) lines[k] = if (lines[k].length >= common) lines[k].substring(common) else ""
        while (lines.isNotEmpty() && lines.first().isBlank()) lines.removeAt(0)
        while (lines.isNotEmpty() && lines.last().isBlank()) lines.removeAt(lines.size - 1)
        return lines.joinToString("\n")
    }
}
