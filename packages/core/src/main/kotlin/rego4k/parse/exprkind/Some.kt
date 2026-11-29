package rego4k.parse.exprkind

import parser4k.Output
import parser4k.Parser
import parser4k.inOrder
import parser4k.optional
import rego4k.ast.exprkind.ExprKind
import rego4k.ast.exprkind.SomeDecl
import rego4k.ast.exprkind.SomeIn
import rego4k.ast.term.Var
import rego4k.parse.Grammar
import rego4k.parse.commaList
import rego4k.parse.keyword
import rego4k.parse.lineSpace
import rego4k.parse.parser
import rego4k.parse.space
import rego4k.parse.term.postfixTerm
import rego4k.parse.term.union

/**
 * `some x, y` ([SomeDecl]), or `some x in xs` and `some k, v in xs` ([SomeIn]).
 * One parser reads both, because they start in the same way.
 */
internal val Grammar.some: Parser<ExprKind> by parser {
    Parser { input ->
        val out = inOrder(keyword("some"), space, commaList(postfixTerm), optional(inOrder(lineSpace, keyword("in"), space, union)))
            .parse(input) ?: return@Parser null
        val (_, _, terms, inPart) = out.payload
        if (inPart != null) {
            val (_, _, _, collection) = inPart
            val kind = when (terms.size) {
                1 -> SomeIn(null, terms[0], collection)
                2 -> SomeIn(terms[0], terms[1], collection)
                else -> return@Parser fail(input, "some x in xs")
            }
            Output(kind, out.nextInput)
        } else {
            if (terms.isEmpty() || terms.any { it !is Var }) return@Parser fail(input, "variable")
            Output(SomeDecl(terms.map { it as Var }), out.nextInput)
        }
    }
}
