package rego4k.parser.terms

import java.nio.CharBuffer
import parser4k.Input
import parser4k.Output
import parser4k.Parser
import rego4k.ast.Expr
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Call
import rego4k.parser.expr
import rego4k.parser.grammar.scannerErrors
import rego4k.ast.terms.TemplateString
import rego4k.ast.sources.Location
import rego4k.ast.terms.Term
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.readEscape
import rego4k.parser.grammar.space
import rego4k.optins.Rego4kVolatile

/** `$"...{expr}..."`, or a raw template `` $`...{expr}...` ``. `\{` is a literal brace. */
@Rego4kVolatile val Grammar.templateString: Parser<Term> by parser {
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
        // The error of a part is at the start of its token: the `$` of the first part, or the `}` before a later part.
        var partStart = o + 1
        var partToken = o
        // As in OPA, the location of a text part starts at the `$` or after the `}`, and ends after the `{` or the quote.
        val textLocations = mutableListOf<Location>()
        // A part that starts with a newline is in column 0 of the next row, as OPA's scanner gives it.
        fun textLocation(end: Int) {
            val start = if (partToken == o) o else partToken + 1
            textLocations += if (s[start] == '\n') location(start + 1).copy(col = 0, text = CharBuffer.wrap(s, start, end)) else location(start, end)
        }
        var escapes = false
        var controls = false
        fun endPart(end: Int) {
            if (!raw && escapes && controls)
                throw error(partToken, "illegal template-string part: ${s.substring(partStart, end + 1)}")
        }
        while (true) {
            if (i >= s.length) throw error(partToken, "non-terminated string")
            val c = s[i]
            if (c < ' ') controls = true
            when {
                c == close -> { endPart(i); i++; break }
                c == '\\' && i + 1 < s.length && s[i + 1] == '{' -> { text.append('{'); i += 2 }
                // A backslash at the end of the source starts no escape sequence: the template string has no end.
                c == '\\' && !raw && i + 1 == s.length -> throw error(partToken, "non-terminated string")
                c == '\\' && !raw -> { escapes = true; i = readEscape(s, i + 1, text) }
                c == '\n' && !raw -> throw error(partToken, "non-terminated string")
                c == '{' -> {
                    endPart(i)
                    if (text.isNotEmpty()) { parts += text.toString(); text.clear(); textLocation(i + 1) }
                    val inner = templateExpression(Input(s, i + 1))
                    val e = inner.payload
                    val term = (e.kind as? TermExpr)?.term?.takeIf { e.with.isEmpty() }
                    parts += term ?: e
                    i = inner.nextInput.offset
                    partStart = i - 1
                    partToken = i - 1
                    escapes = false
                    controls = false
                }
                else -> { text.append(c); i++ }
            }
        }
        if (text.isNotEmpty()) { parts += text.toString(); textLocation(i) }
        Output(TemplateString(parts, textLocations = textLocations), input.copy(offset = i))
    }
}

/**
 * The expression of a template string after a `{`, and the input after the `}` that ends it. As in OPA
 * (`parseTemplateStringParts`), the expression is an expression of a body, but not `not`, `=`, `:=`, `every` or `some`.
 * If the expression fails, OPA gives only its first error, and no error of the constructs around the template string.
 */
private fun Grammar.templateExpression(input: Input): Output<Expr> {
    val start = space.parse(input)!!.nextInput
    if (src.startsWith("}", start.offset)) throw error(start.offset, "empty template-string expression")
    val e = expr.parse(start)?.takeUnless { errorKept } ?: throw firstError()
    val kind = e.payload.kind
    val unexpected = when {
        kind is Not -> "negation ('not')"
        kind is Every -> "'every'"
        kind is SomeDecl || kind is SomeIn -> "'some'"
        kind is TermExpr && (kind.term as? Call)?.opName == "eq" -> "unification ('=')"
        kind is TermExpr && (kind.term as? Call)?.opName == "assign" -> "assignment (':=')"
        else -> null
    }
    unexpected?.let { throw error(start.offset, "unexpected $it in template-string expression") }
    val end = space.parse(e.nextInput)!!.nextInput
    scannerErrors(src, end.offset).firstOrNull { it != "illegal token" }?.let { throw error(end.offset, it) }
    if (!src.startsWith("}", end.offset)) throw error(end.offset, "expected } to end template string expression")
    return Output(e.payload, end.copy(offset = end.offset + 1))
}
