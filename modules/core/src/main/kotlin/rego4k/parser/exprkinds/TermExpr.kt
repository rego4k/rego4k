package rego4k.parser.exprkinds

import parser4k.Output
import parser4k.Parser
import parser4k.inOrder
import rego4k.ast.terms.Term
import rego4k.parser.terms.call
import rego4k.parser.terms.infixTerm
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.optins.Rego4kVolatile

/**
 * The term of a [TermExpr]: a term, `a = b` (`eq`), `a := b` (`assign`), or `k, v in xs` (`internal.member_3`).
 * As in OPA, a newline before `=` or `:=` does not end the term.
 */
@Rego4kVolatile val Grammar.termExpr: Parser<Term> by parser {
    Parser { input ->
        val left = infixTerm.parse(input) ?: return@Parser null
        val at = space.parse(left.nextInput)!!.nextInput
        val s = at.value
        val o = at.offset
        val op = when {
            s.startsWith(":=", o) -> "assign"
            s.startsWith("=", o) && !s.startsWith("==", o) -> "eq"
            else -> return@Parser left
        }
        val right = inOrder(space, infixTerm).parse(at.copy(offset = o + if (op == "assign") 2 else 1))
            ?: return@Parser fail(at, "term")
        val operator = location(o, o + if (op == "assign") 2 else 1)
        Output(call(op, listOf(left.payload, right.payload.second), location(input.offset, right.nextInput.offset), operator), right.nextInput)
    }
}
