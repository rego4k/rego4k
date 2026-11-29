package rego4k.parse

import parser4k.Parser
import parser4k.inOrder
import parser4k.map
import parser4k.zeroOrMore
import rego4k.ast.With
import rego4k.parse.term.refTerm
import rego4k.parse.term.term

/** `with target as value`. */
internal val Grammar.withClause: Parser<With> by parser {
    inOrder(space, keyword("with"), space, refTerm, space, keyword("as"), space, term)
        .map { (_, _, _, target, _, _, _, value) -> With(target, value) }
}

/** Zero or more `with` clauses. */
internal val Grammar.withs: Parser<List<With>> by parser { zeroOrMore(withClause) }
