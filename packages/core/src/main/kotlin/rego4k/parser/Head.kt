package rego4k.parser

import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.map
import parser4k.oneOf
import parser4k.zeroOrMore
import rego4k.values.Str
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.parser.terms.infixTerm
import rego4k.parser.terms.term
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.anyWord
import rego4k.parser.grammar.commaList
import rego4k.parser.grammar.identifier
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.parser.grammar.token

// The parts of a rule head. The rule parsers (Rule.kt) put them together into a [rego4k.ast.Head].

/** The name of the rule, with an optional path: `p`, `p.q`, `p[x]`. As in OPA, a keyword can start a path: `if.q`. */
internal val Grammar.headRef: Parser<Ref> by parser {
    Parser { input ->
        val name = atKeywordRefStart(identifier, input) ?: return@Parser null
        val path = zeroOrMore(
            oneOf(
                inOrder(char('.'), anyWord).map<_, Term> { (_, word) -> Scalar(Str(word)) },
                inOrder(char('['), space, term, space, token("]")).map<_, Term> { (_, _, key, _, _) -> key },
            )
        ).parse(name.nextInput)!!
        Output(Ref(Var(name.payload), path.payload), path.nextInput)
    }
}

/** The parameters of a function: `(x, y)`. */
internal val Grammar.functionArgs: Parser<List<Term>> by parser {
    inOrder(char('('), space, commaList(term), space, token(")")).map { (_, _, args, _, _) -> args }
}

/** `:=` (true) or `=` (false), before the value of a rule. */
internal val Grammar.assignOperator: Parser<Boolean> by parser {
    Parser { input ->
        val s = input.value
        val o = input.offset
        when {
            s.startsWith(":=", o) -> Output(true, input.copy(offset = o + 2))
            s.startsWith("=", o) && !s.startsWith("==", o) -> Output(false, input.copy(offset = o + 1))
            else -> fail(input, "':=' or '='")
        }
    }
}

/** `:= value` or `= value`: whether the operator is `:=`, and the value. */
internal val Grammar.headValue: Parser<Pair<Boolean, Term>> by parser {
    inOrder(space, assignOperator, space, infixTerm).map { (_, assign, _, value) -> assign to value }
}
