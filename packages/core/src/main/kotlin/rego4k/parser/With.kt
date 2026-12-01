package rego4k.parser

import parser4k.Parser
import parser4k.inOrder
import parser4k.map
import parser4k.zeroOrMore
import rego4k.ast.With
import rego4k.parser.terms.refTerm
import rego4k.parser.terms.infixTerm
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space

/** `with target as value`. */
internal val Grammar.withClause: Parser<With> by parser {
    inOrder(space, keyword("with"), space, refTerm, space, keyword("as"), space, infixTerm)
        .map { (_, _, _, target, _, _, _, value) -> With(target, value) }
}

/** Zero or more `with` clauses. */
internal val Grammar.withs: Parser<List<With>> by parser { zeroOrMore(withClause) }
