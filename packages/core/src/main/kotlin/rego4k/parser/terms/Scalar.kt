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
import rego4k.parser.grammar.isIdentPart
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

/** `1`, `-2.5`, `.5`, `1e10`. The number keeps its source text. */
internal val Grammar.number: Parser<Term> by parser {
    Parser { input ->
        val s = input.value
        var i = input.offset
        fun digits(): Boolean {
            val start = i
            while (i < s.length && s[i].isDigit()) i++
            return i > start
        }
        if (i < s.length && s[i] == '-') i++
        if (i + 1 < s.length && s[i] == '.' && s[i + 1].isDigit()) { i++; digits() } // `.5`
        else {
            if (!digits()) return@Parser fail(input, "number")
            if (i + 1 < s.length && s[i] == '.' && s[i + 1].isDigit()) { i++; digits() }
        }
        if (i < s.length && (s[i] == 'e' || s[i] == 'E')) {
            val save = i
            i++
            if (i < s.length && (s[i] == '+' || s[i] == '-')) i++
            if (!digits()) i = save
        }
        if (i < s.length && isIdentPart(s[i])) return@Parser fail(input, "number")
        val text = s.substring(input.offset, i)
        Output(Scalar(Num(BigDecimal(text), text)), input.copy(offset = i))
    }
}

/** A string: `"..."` with escapes, or a raw string in backticks. */
internal val Grammar.string: Parser<String> by parser { oneOf(doubleQuoted, rawString) }

private val Grammar.doubleQuoted: Parser<String> by parser {
    Parser { input ->
        val s = input.value
        if (input.offset >= s.length || s[input.offset] != '"') return@Parser fail(input, "string")
        val sb = StringBuilder()
        var i = input.offset + 1
        while (i < s.length && s[i] != '"') {
            when (s[i]) {
                '\\' -> i = readEscape(s, i + 1, sb)
                '\n' -> throw RegoException.parse(location(i), "non-terminated string")
                else -> sb.append(s[i++])
            }
        }
        if (i >= s.length) throw RegoException.parse(location(input.offset), "non-terminated string")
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
