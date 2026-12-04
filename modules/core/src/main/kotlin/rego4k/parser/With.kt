package rego4k.parser

import parser4k.Output
import parser4k.Parser
import parser4k.inOrder
import parser4k.zeroOrMore
import rego4k.ast.With
import rego4k.parser.terms.refTerm
import rego4k.parser.terms.infixTerm
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.identifier
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.optins.Rego4kVolatile

/**
 * `with target as value`. As in OPA (`parseWith`), an identifier must start the target, and `as` must come after the
 * target. If not, the note is `expected ident` or `expected as keyword`.
 */
@Rego4kVolatile val Grammar.withClause: Parser<With> by parser {
    val start = inOrder(space, keyword("with"), space)
    Parser { input ->
        val at = start.parse(input)?.nextInput ?: return@Parser null
        identifier.parse(at) ?: return@Parser null.also { note(at.offset, "expected ident") }
        val target = refTerm.parse(at) ?: return@Parser null
        val asAt = space.parse(target.nextInput)!!.nextInput
        val afterAs = keyword("as").parse(asAt) ?: return@Parser null.also { note(asAt.offset, "expected as keyword") }
        val value = inOrder(space, infixTerm).parse(afterAs.nextInput) ?: return@Parser null
        val keyword = space.parse(input)!!.nextInput.offset
        Output(With(target.payload, value.payload.second, location(keyword, value.nextInput.offset)), value.nextInput)
    }
}

/** Zero or more `with` clauses. */
@Rego4kVolatile val Grammar.withs: Parser<List<With>> by parser { zeroOrMore(withClause) }
