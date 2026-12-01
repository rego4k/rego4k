package rego4k.parser.exprkinds

import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.map
import parser4k.zeroOrMore
import rego4k.ast.exprkinds.ExprKind
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.terms.Call
import rego4k.ast.terms.Var
import rego4k.parser.terms.infixTerm
import rego4k.parser.terms.variable
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space

/**
 * `some x in xs` and `some k, v in xs` ([SomeIn]), or `some x, y` ([SomeDecl]).
 * As in OPA, the parser first reads an [infixTerm] after `some`. If the term is an `in` call, the expression is a [SomeIn].
 * If not, the expression declares one or more vars, with a comma between two vars.
 */
internal val Grammar.some: Parser<ExprKind> by parser {
    Parser { input ->
        val start = inOrder(keyword("some"), space).parse(input)?.nextInput ?: return@Parser null
        val membership = infixTerm.parse(start)
        val call = membership?.payload as? Call
        when (call?.opName) {
            "internal.member_2" -> return@Parser Output(SomeIn(null, call.args[0], call.args[1]), membership.nextInput)
            "internal.member_3" -> return@Parser Output(SomeIn(call.args[0], call.args[1], call.args[2]), membership.nextInput)
        }
        declaredVars.parse(start)
    }
}

/** The vars of `some x, y`. As in OPA, a comma must come between two vars: `some x,` is a parse error. */
private val Grammar.declaredVars: Parser<ExprKind> by parser {
    inOrder(variable, zeroOrMore(inOrder(space, char(','), space, variable).map { (_, _, _, v) -> v }))
        .map { (first, more) -> SomeDecl((listOf(first) + more).map { it as Var }) }
}
