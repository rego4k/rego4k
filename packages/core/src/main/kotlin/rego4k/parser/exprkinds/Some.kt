package rego4k.parser.exprkinds

import parser4k.Output
import parser4k.Parser
import parser4k.inOrder
import parser4k.optional
import rego4k.ast.exprkinds.ExprKind
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.terms.Var
import rego4k.parser.terms.postfixTerm
import rego4k.parser.terms.comparison
import rego4k.ast.traversals.terms
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.commaList
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.lineSpace
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space

/**
 * `some x, y` ([SomeDecl]), or `some x in xs` and `some k, v in xs` ([SomeIn]).
 * One parser reads both, because they start in the same way.
 */
internal val Grammar.some: Parser<ExprKind> by parser {
    Parser { input ->
        val out = inOrder(keyword("some"), space, commaList(postfixTerm), optional(inOrder(lineSpace, keyword("in"), space, comparison)))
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
