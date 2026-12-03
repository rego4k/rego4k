package rego4k.parser.terms

import parser4k.Output
import parser4k.Parser
import parser4k.map
import parser4k.oneOf
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Num
import rego4k.values.Str
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import java.math.BigDecimal
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.isIdentStart
import kotlin.math.abs
import kotlin.math.ln
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.readEscape
import rego4k.parser.grammar.scanString
import rego4k.parser.grammar.space
import rego4k.optins.Rego4kVolatile

/** A number, a string, `true`, `false` or `null`. */
@Rego4kVolatile val Grammar.scalar: Parser<Term> by parser {
    oneOf(
        number,
        string.map { Scalar(Str(it)) },
        keyword("true").map { Scalar(Bool.TRUE) },
        keyword("false").map { Scalar(Bool.FALSE) },
        keyword("null").map { Scalar(Null) },
    )
}

/**
 * `1`, `2.5`, `.5`, `1e10`, as OPA's scanner reads them. The number keeps its source text. A `-` is a part of [unary].
 * As in OPA, a number cannot have a leading zero (`01`), and its binary exponent must be in the range -100000 to 100000.
 */
@Rego4kVolatile val Grammar.number: Parser<Term> by parser {
    Parser { input ->
        val s = input.value
        val start = input.offset
        var i = start
        fun isDecimal(k: Int) = k < s.length && s[k] in '0'..'9'
        fun digits(): Boolean = isDecimal(i).also { while (isDecimal(i)) i++ }
        if (!isDecimal(i) && !(i < s.length && s[i] == '.' && isDecimal(i + 1))) {
            // As in OPA, a `.` starts a number. If no number comes after it, OPA's note is `expected number`.
            if (i < s.length && s[i] == '.') note(space.parse(input.copy(offset = i + 1))!!.nextInput.offset, "expected number")
            return@Parser fail(input, "number")
        }
        // A number with an error of OPA's scanner is an illegal token (see [rego4k.parser.grammar.scannerErrors]).
        digits()
        if (i < s.length && s[i] == '.') {
            i++
            if (!digits()) return@Parser fail(input, "number")
        }
        if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
            i++
            if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
            if (!digits()) return@Parser fail(input, "number")
        }
        if (i < s.length && isIdentStart(s[i])) return@Parser fail(input, "number")
        val text = s.substring(start, i)
        if (text.length > 1 && text[0] == '0' && text[1] !in ".eE")
            throw error(start, "unexpected number token: expected number without leading zero")
        Output(Scalar(numberValue(text, start)), input.copy(offset = i))
    }
}

/** The number with the source [text] at [start]. As in OPA, it is an error if the binary exponent is out of range. */
private fun Grammar.numberValue(text: String, start: Int): Num {
    val n = try {
        BigDecimal(text)
    } catch (e: NumberFormatException) {
        throw error(start, "unexpected number token: invalid float")
    }
    if (n.signum() != 0 && abs(n.unscaledValue().bitLength() - n.scale() * LOG2_10) > MAX_BINARY_EXPONENT)
        throw error(start, "number too big")
    return Num(n, text)
}

private val LOG2_10 = ln(10.0) / ln(2.0)
private const val MAX_BINARY_EXPONENT = 100_000

/**
 * A string: `"..."` with escapes, or a raw string in backticks. A string with an error of OPA's scanner fails, for example
 * a string without its closing quote or with an escape that is not valid. Then the parse error is the error of OPA's
 * scanner at the start of the string ([rego4k.parser.grammar.scannerErrors]).
 */
@Rego4kVolatile val Grammar.string: Parser<String> by parser { oneOf(doubleQuoted, rawString) }

private val Grammar.doubleQuoted: Parser<String> by parser {
    Parser { input ->
        val s = input.value
        if (input.offset >= s.length || s[input.offset] != '"') return@Parser fail(input, "string")
        if (scanString(s, input.offset).errors.isNotEmpty()) return@Parser fail(input, "string")
        val sb = StringBuilder()
        var i = input.offset + 1
        var escapes = false
        var controls = false
        while (s[i] != '"') {
            if (s[i] == '\\') {
                escapes = true
                i = readEscape(s, i + 1, sb)
            } else {
                if (s[i] < ' ') controls = true
                sb.append(s[i++])
            }
        }
        // As in OPA, a string with an escape must be valid JSON, and JSON does not allow a control character.
        if (escapes && controls) throw error(input.offset, "illegal string literal: ${s.substring(input.offset, i + 1)}")
        Output(sb.toString(), input.copy(offset = i + 1))
    }
}

private val Grammar.rawString: Parser<String> by parser {
    Parser { input ->
        val s = input.value
        if (input.offset >= s.length || s[input.offset] != '`') return@Parser fail(input, "string")
        val end = s.indexOf('`', input.offset + 1)
        if (end < 0) return@Parser fail(input, "string")
        Output(s.substring(input.offset + 1, end), input.copy(offset = end + 1))
    }
}
