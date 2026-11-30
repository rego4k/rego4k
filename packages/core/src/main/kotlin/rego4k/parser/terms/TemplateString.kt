package rego4k.parser.terms

import parser4k.Input
import parser4k.Output
import parser4k.Parser
import parser4k.inOrder
import parser4k.zeroOrMore
import rego4k.errors.RegoException
import rego4k.ast.Expr
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.TemplateString
import rego4k.ast.terms.Term
import rego4k.parser.withClause
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.readEscape
import rego4k.parser.grammar.space
import rego4k.parser.grammar.token
import rego4k.parser.withs

/** `$"...{expr}..."`, or a raw template `` $`...{expr}...` ``. `\{` is a literal brace. */
internal val Grammar.templateString: Parser<Term> by parser {
    Parser { input ->
        val s = input.value
        val o = input.offset
        if (o + 1 >= s.length || s[o] != '$' || (s[o + 1] != '"' && s[o + 1] != '`')) return@Parser fail(input, "template string")
        val raw = s[o + 1] == '`'
        val close = s[o + 1]
        val parts = mutableListOf<Any>()
        val text = StringBuilder()
        var i = o + 2
        // As in OPA, a part with an escape must be valid JSON, and JSON does not allow a control character.
        var partStart = o + 1
        var escapes = false
        var controls = false
        fun endPart(end: Int) {
            if (!raw && escapes && controls)
                throw RegoException.parse(location(partStart), "illegal template-string part: ${s.substring(partStart, end + 1)}")
        }
        while (true) {
            if (i >= s.length) throw RegoException.parse(location(o), "non-terminated template string")
            val c = s[i]
            if (c < ' ') controls = true
            when {
                c == close -> { endPart(i); i++; break }
                c == '\\' && i + 1 < s.length && s[i + 1] == '{' -> { text.append('{'); i += 2 }
                c == '\\' && !raw -> { escapes = true; i = readEscape(s, i + 1, text) }
                c == '\n' && !raw -> throw RegoException.parse(location(i), "non-terminated template string")
                c == '{' -> {
                    endPart(i)
                    if (text.isNotEmpty()) { parts += text.toString(); text.clear() }
                    val inner = inOrder(space, term, zeroOrMore(withClause), space, token("}")).parse(Input(s, i + 1))
                        ?: throw RegoException.parse(location(furthest), "invalid template expression")
                    val (_, t, withs, _, _) = inner.payload
                    parts += if (withs.isEmpty()) t else Expr(TermExpr(t), with = withs, location = location(i))
                    i = inner.nextInput.offset
                    partStart = i - 1
                    escapes = false
                    controls = false
                }
                else -> { text.append(c); i++ }
            }
        }
        if (text.isNotEmpty()) parts += text.toString()
        Output(TemplateString(parts), input.copy(offset = i))
    }
}
