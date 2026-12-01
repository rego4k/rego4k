package rego4k.parser.exprkinds

import parser4k.Output
import parser4k.Parser
import parser4k.inOrder
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.ExprKind
import rego4k.ast.terms.Call
import rego4k.ast.terms.Var
import rego4k.parser.bodyBefore
import rego4k.parser.terms.infixTerm
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.parser.grammar.token

/**
 * `every x in xs { ... }`, or `every k, v in xs { ... }`.
 * As in OPA, the parser reads an [infixTerm] after `every`, which must be an `in` call. The key and the value must be vars,
 * and the body cannot be empty.
 */
internal val Grammar.every: Parser<ExprKind> by parser {
    Parser { input ->
        val start = inOrder(keyword("every"), space).parse(input)?.nextInput ?: return@Parser null
        val head = infixTerm.parse(start) ?: return@Parser null
        val call = head.payload as? Call
        val (key, value, domain) = when (call?.opName) {
            "internal.member_2" -> Triple(null, call.args[0], call.args[1])
            "internal.member_3" -> Triple(call.args[0], call.args[1], call.args[2])
            else -> return@Parser fail(start, "every x in xs")
        }
        if ((key != null && key !is Var) || value !is Var) return@Parser fail(start, "variable")
        val open = inOrder(space, token("{"), space).parse(head.nextInput)?.nextInput ?: return@Parser null
        if (token("}").parse(open) != null) throw error(open.offset, "found empty body")
        val rest = inOrder(bodyBefore("}"), space, token("}")).parse(open) ?: return@Parser null
        Output(Every(key, value, domain, rest.payload.first), rest.nextInput)
    }
}
