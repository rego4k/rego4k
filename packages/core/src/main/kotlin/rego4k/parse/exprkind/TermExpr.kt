package rego4k.parse.exprkind

import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import rego4k.ast.exprkind.TermExpr
import rego4k.ast.term.Term
import rego4k.parse.Grammar
import rego4k.parse.lineSpace
import rego4k.parse.parser
import rego4k.parse.space
import rego4k.parse.term.call
import rego4k.parse.term.keyValueMembership
import rego4k.parse.term.term

/**
 * The term of a [TermExpr]: a term, `a = b` (`eq`), `a := b` (`assign`), or `k, v in xs` (`internal.member_3`).
 * `=` and `:=` must be on the same line as the left term.
 */
internal val Grammar.termExpr: Parser<Term> by parser {
    Parser { input ->
        val left = term.parse(input) ?: return@Parser null
        inOrder(space, char(','), space, term).parse(left.nextInput)?.let { out ->
            val (_, _, _, right) = out.payload
            keyValueMembership(left.payload, right, location(input.offset))?.let { return@Parser Output(it, out.nextInput) }
        }
        val at = lineSpace.parse(left.nextInput)!!.nextInput
        val s = at.value
        val o = at.offset
        val op = when {
            s.startsWith(":=", o) -> "assign"
            s.startsWith("=", o) && !s.startsWith("==", o) -> "eq"
            else -> return@Parser left
        }
        val right = inOrder(space, term).parse(at.copy(offset = o + if (op == "assign") 2 else 1))
            ?: return@Parser fail(at, "term")
        Output(call(op, listOf(left.payload, right.payload.second), location(input.offset)), right.nextInput)
    }
}
