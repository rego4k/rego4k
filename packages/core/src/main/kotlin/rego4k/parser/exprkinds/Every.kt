package rego4k.parser.exprkinds

import parser4k.Output
import parser4k.Parser
import parser4k.inOrder
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.ExprKind
import rego4k.parser.braceBody
import rego4k.parser.terms.postfixTerm
import rego4k.parser.terms.comparison
import rego4k.ast.traversals.terms
import rego4k.parser.body
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.commaList
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.lineSpace
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space

/** `every x in xs { ... }`, or `every k, v in xs { ... }`. */
internal val Grammar.every: Parser<ExprKind> by parser {
    Parser { input ->
        val head = inOrder(keyword("every"), space, commaList(postfixTerm), lineSpace, keyword("in"), space).parse(input)
            ?: return@Parser null
        val rest = inOrder(comparison, space, braceBody).parse(head.nextInput)
            ?: return@Parser fail(head.nextInput, "every domain and body")
        val (_, _, terms, _, _, _) = head.payload
        val (domain, _, body) = rest.payload
        val kind = when (terms.size) {
            1 -> Every(null, terms[0], domain, body)
            2 -> Every(terms[0], terms[1], domain, body)
            else -> return@Parser fail(input, "every x in xs")
        }
        Output(kind, rest.nextInput)
    }
}
