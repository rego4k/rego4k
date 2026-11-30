package rego4k.parsing

import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.map
import parser4k.oneOf
import parser4k.optional
import rego4k.ast.Body
import rego4k.ast.Expr

/** The body of a query or a comprehension: one or more expressions. A `;` or a newline separates them. */
internal val Grammar.body: Parser<Body> by parser {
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

/** `{ ... }`: a body in braces. It can be empty. */
internal val Grammar.braceBody: Parser<Body> by parser {
    inOrder(token("{"), space, optional(body), space, token("}")).map { (_, _, body, _, _) -> body ?: emptyList() }
}
