package rego4k.parser

import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.map
import parser4k.oneOf
import parser4k.optional
import rego4k.ast.Body
import rego4k.ast.Expr
import parser4k.Input
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.anyWord
import rego4k.parser.grammar.isReserved
import rego4k.parser.grammar.lineSpace
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.parser.grammar.token
import rego4k.optins.Rego4kVolatile

/** The body of a query or a comprehension: one or more expressions. A `;` or a newline separates them. */
@Rego4kVolatile val Grammar.body: Parser<Body> by parser {
    Parser { input ->
        val out = mutableListOf<Expr>()
        val first = expr.parse(input) ?: return@Parser fail(input, "expression")
        out += first.payload
        var cur = first.nextInput
        while (true) {
            val separator = inOrder(lineSpace, oneOf(char(';'), char('\n')), space).parse(cur) ?: break
            val next = expr.parse(separator.nextInput) ?: break
            out += next.payload
            cur = next.nextInput
        }
        Output(out, cur)
    }
}

/**
 * A [body] before the token [end]. If a token that is not `;` or [end] comes after an expression on the same line,
 * OPA's note is `expected \n or ; or }`, and it can have a hint ([missingKeywordHint]).
 */
@Rego4kVolatile fun Grammar.bodyBefore(end: String): Parser<Body> = Parser { input ->
    body.parse(input)?.also { out ->
        val at = lineSpace.parse(out.nextInput)!!.nextInput.offset
        // As in OPA, the note is only for the first error of the parse. After an error of the scanner, the body ends without an error.
        if (src.getOrNull(at) != '\n' && src.getOrNull(at) != ';' && !src.startsWith(end, at) && !errorKept) {
            if (hasScannerError(at)) partEnded(at) else note(at, "expected \\n or ; or $end" + missingKeywordHint(at))
        }
    }
}

/**
 * OPA's hint for the token at [offset] after an expression of a body, or an empty text. As in OPA
 * (`hintMissingInfixKeyword`), the hint names the import of `and` or `or` if the module does not import the keyword.
 */
private fun Grammar.missingKeywordHint(offset: Int): String {
    val word = anyWord.parse(Input(src, offset))?.payload?.takeIf { (it == "and" || it == "or") && !isReserved(it) } ?: return ""
    return " (hint: `import future.keywords.$word` for `x $word y` expressions)"
}

/** `{ ... }`: a body in braces. It can be empty. */
@Rego4kVolatile val Grammar.braceBody: Parser<Body> by parser {
    inOrder(token("{"), space, optional(bodyBefore("}")), space, token("}")).map { (_, _, body, _, _) -> body ?: emptyList() }
}
