package rego4k.parser.exprkinds

import parser4k.Input
import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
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
import rego4k.parser.grammar.tokenAt
import rego4k.optins.Rego4kVolatile

/**
 * `some x in xs` and `some k, v in xs` ([SomeIn]), or `some x, y` ([SomeDecl]).
 * As in OPA (`parseSome`), the parser first reads an [infixTerm] after `some`. If the term is an `in` call, the
 * expression is a [SomeIn]. Another call is an error. If the term is not a call, the parser forgets the failures of
 * the term, and the expression declares one or more vars.
 */
@Rego4kVolatile val Grammar.some: Parser<ExprKind> by parser {
    Parser { input ->
        val start = inOrder(keyword("some"), space).parse(input)?.nextInput ?: return@Parser null
        val keyword = location(input.offset, input.offset + "some".length)
        val membership = speculative { infixTerm.parse(start)?.takeIf { it.payload is Call } }
            ?: return@Parser declaredVars.parse(start)?.let { Output(SomeDecl(it.payload, keyword), it.nextInput) }
        val call = membership.payload as Call
        when (call.opName) {
            "internal.member_2" -> Output(SomeIn(null, call.args[0], call.args[1], keyword, call.location, call.op.location), membership.nextInput)
            "internal.member_3" -> Output(SomeIn(call.args[0], call.args[1], call.args[2], keyword, call.location, call.op.location), membership.nextInput)
            else -> expected(space.parse(membership.nextInput)!!.nextInput.offset, "`x in xs` or `x, y in xs` expression")
        }
    }
}

/** The vars of `some x, y`. As in OPA, a var must come after `some` and after each comma: `some x,` is a parse error. */
private val Grammar.declaredVars: Parser<List<Var>> by parser {
    val comma = inOrder(space, char(','), space)
    Parser { input ->
        val vars = mutableListOf<Var>()
        var end = input
        var next: Input? = input
        while (next != null) {
            val v = variable.parse(next) ?: return@Parser expected(next.offset, "var")
            vars += v.payload as Var
            end = v.nextInput
            next = comma.parse(end)?.nextInput
        }
        Output(vars, end)
    }
}

/** OPA's error for an unexpected token at [offset], where the parser of `some` expects [what]. */
private fun Grammar.expected(offset: Int, what: String): Output<Nothing>? {
    val token = tokenAt(offset) ?: return fail(Input(src, offset), what)
    return failWith(offset, "unexpected $token: expected $what")
}
