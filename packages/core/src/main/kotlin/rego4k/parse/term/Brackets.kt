package rego4k.parse.term

import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import rego4k.ast.term.ArrayCompr
import rego4k.ast.term.ArrayTerm
import rego4k.ast.term.Term
import rego4k.parse.Grammar
import rego4k.parse.body
import rego4k.parse.commaList
import rego4k.parse.parser
import rego4k.parse.space
import rego4k.parse.token

/**
 * `[...]`: an [ArrayTerm] such as `[1, 2]`, or an [ArrayCompr] such as `[x | some x in xs]`.
 * One parser reads both, because they start in the same way.
 */
internal val Grammar.brackets: Parser<Term> by parser {
    Parser { input ->
        val open = inOrder(char('['), space).parse(input) ?: return@Parser fail(input, "'['")
        // The head of a comprehension is a term without `|`, so that the `|` can end it.
        intersection.parse(open.nextInput)?.let { head ->
            inOrder(space, char('|'), space).parse(head.nextInput)?.let { bar ->
                val rest = inOrder(body, space, token("]")).parse(bar.nextInput) ?: return@Parser fail(bar.nextInput, "comprehension body")
                val (body, _, _) = rest.payload
                return@Parser Output(ArrayCompr(head.payload, body), rest.nextInput)
            }
        }
        val items = inOrder(commaList(term), space, token("]")).parse(open.nextInput) ?: return@Parser null
        val (terms, _, _) = items.payload
        Output(ArrayTerm(terms), items.nextInput)
    }
}
