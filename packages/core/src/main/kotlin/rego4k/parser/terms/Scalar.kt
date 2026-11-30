package rego4k.parser.terms

import parser4k.Output
import parser4k.Parser
import parser4k.map
import parser4k.oneOf
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Num
import rego4k.errors.RegoException
import rego4k.values.Str
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import java.math.BigDecimal
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.isIdentStart
import rego4k.ast.sources.Location
import kotlin.math.abs
import kotlin.math.ln
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.readEscape

/** A number, a string, `true`, `false` or `null`. */
internal val Grammar.scalar: Parser<Term> by parser {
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
internal val Grammar.number: Parser<Term> by parser {
    Parser { input ->
        val s = input.value
        val start = input.offset
        val at = location(start)
        var i = start
        fun isDecimal(k: Int) = k < s.length && s[k] in '0'..'9'
        fun digits(): Boolean = isDecimal(i).also { while (isDecimal(i)) i++ }
        if (!isDecimal(i) && !(i < s.length && s[i] == '.' && isDecimal(i + 1))) return@Parser fail(input, "number")
        digits()
        if (i < s.length && s[i] == '.') {
            i++
            if (!digits()) throw RegoException.parse(at, "expected fraction")
        }
        if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
            i++
            if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
            if (!digits()) throw RegoException.parse(at, "expected exponent")
        }
        if (i < s.length && isIdentStart(s[i])) throw RegoException.parse(at, "illegal number format")
        val text = s.substring(start, i)
        if (text.length > 1 && text[0] == '0' && text[1] !in ".eE")
            throw RegoException.parse(at, "unexpected number token: expected number without leading zero")
        Output(Scalar(numberValue(text, at)), input.copy(offset = i))
    }
}

/** The number with the source [text]. As in OPA, it is an error if the binary exponent is out of range. */
internal fun numberValue(text: String, at: Location): Num {
    val n = try {
        BigDecimal(text)
    } catch (e: NumberFormatException) {
        throw RegoException.parse(at, "unexpected number token: invalid float")
    }
    if (n.signum() != 0 && abs(n.unscaledValue().bitLength() - n.scale() * LOG2_10) > MAX_BINARY_EXPONENT)
        throw RegoException.parse(at, "number too big")
    return Num(n, text)
}

private val LOG2_10 = ln(10.0) / ln(2.0)
private const val MAX_BINARY_EXPONENT = 100_000

/** A string: `"..."` with escapes, or a raw string in backticks. */
internal val Grammar.string: Parser<String> by parser { oneOf(doubleQuoted, rawString) }

private val Grammar.doubleQuoted: Parser<String> by parser {
    Parser { input ->
        val s = input.value
        if (input.offset >= s.length || s[input.offset] != '"') return@Parser fail(input, "string")
        val sb = StringBuilder()
        var i = input.offset + 1
        var escapes = false
        var controls = false
        while (i < s.length && s[i] != '"') {
            when (s[i]) {
                '\\' -> { escapes = true; i = readEscape(s, i + 1, sb) }
                '\n' -> throw RegoException.parse(location(i), "non-terminated string")
                else -> { if (s[i] < ' ') controls = true; sb.append(s[i++]) }
            }
        }
        if (i >= s.length) throw RegoException.parse(location(input.offset), "non-terminated string")
        // As in OPA, a string with an escape must be valid JSON, and JSON does not allow a control character.
        if (escapes && controls) throw RegoException.parse(location(input.offset), "illegal string literal: ${s.substring(input.offset, i + 1)}")
        Output(sb.toString(), input.copy(offset = i + 1))
    }
}

private val Grammar.rawString: Parser<String> by parser {
    Parser { input ->
        val s = input.value
        if (input.offset >= s.length || s[input.offset] != '`') return@Parser fail(input, "string")
        val end = s.indexOf('`', input.offset + 1)
        if (end < 0) throw RegoException.parse(location(input.offset), "non-terminated raw string")
        Output(s.substring(input.offset + 1, end), input.copy(offset = end + 1))
    }
}
