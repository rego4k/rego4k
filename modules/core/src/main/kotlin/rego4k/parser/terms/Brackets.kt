package rego4k.parser.terms

import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import rego4k.ast.terms.ArrayCompr
import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.Term
import rego4k.parser.bodyBefore
import rego4k.ast.traversals.terms
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.commaList
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.parser.grammar.token
import rego4k.optins.Rego4kVolatile

/**
 * `[...]`: an [ArrayTerm] such as `[1, 2]`, or an [ArrayCompr] such as `[x | some x in xs]`.
 * One parser reads both, because they start in the same way.
 */
@Rego4kVolatile val Grammar.brackets: Parser<Term> by parser {
    Parser { input ->
        val open = inOrder(char('['), space).parse(input) ?: return@Parser fail(input, "'['")
        // As in OPA, a comma can come after the `[`. Then the brackets hold an array: `[, 1]` is `[1]`.
        inOrder(char(','), space).parse(open.nextInput)?.let { comma ->
            val items = inOrder(commaList(term, "]"), space, token("]")).parse(comma.nextInput)
            val (terms, _, _) = items?.payload?.takeIf { (terms, _, _) -> terms.isNotEmpty() } ?: return@Parser fail(comma.nextInput, "term")
            return@Parser Output(ArrayTerm(terms), items.nextInput)
        }
        // As in OPA, the head of a comprehension is a term without operators. After an operator, the brackets hold
        // an array, and a `|` is a set union: `[x & y | z]` is an array with one item.
        // If the body after the `|` fails at a `,`, the `|` is a set union in the first item, as in OPA: `[a | b, c]`.
        // If the body fails at a different token, the brackets fail.
        unary.parse(open.nextInput)?.let { head ->
            inOrder(space, char('|'), space).parse(head.nextInput)?.let { bar ->
                val (rest, reached) = failuresOf { inOrder(bodyBefore("]"), space, token("]")).parse(bar.nextInput) }
                if (rest != null) return@Parser Output(ArrayCompr(head.payload, rest.payload.first), rest.nextInput)
                if (reached != null && src.getOrNull(reached) != ',') return@Parser null
            }
        }
        val items = inOrder(commaList(term, "]"), space, token("]")).parse(open.nextInput) ?: return@Parser null
        val (terms, _, _) = items.payload
        Output(ArrayTerm(terms), items.nextInput)
    }
}
