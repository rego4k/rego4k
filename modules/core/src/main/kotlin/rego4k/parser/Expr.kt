package rego4k.parser

import parser4k.Output
import parser4k.Parser
import parser4k.inOrder
import parser4k.map
import parser4k.oneOf
import rego4k.ast.Expr
import rego4k.ast.exprkinds.ExprKind
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.TermExpr
import rego4k.parser.exprkinds.every
import rego4k.parser.exprkinds.logicExpr
import rego4k.parser.exprkinds.some
import rego4k.parser.exprkinds.termExpr
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.optins.Rego4kVolatile

/**
 * One expression of a body. If the module enables `and`, `or` and `not { }`, the grammar is [logicExpr].
 * Otherwise it is [simpleExpr].
 */
@Rego4kVolatile val Grammar.expr: Parser<Expr> by parser {
    Parser { input -> atKeywordRefStart(if (logicOps) logicExpr else simpleExpr, input) }
}

/**
 * `[not] (some ... | every ... | term) [with ...]`. `not` cannot come before `some` or `every`.
 * As in OPA, `some x` without `in` cannot have `with` modifiers.
 */
private val Grammar.simpleExpr: Parser<Expr> by parser {
    Parser { input ->
        val not = inOrder(keyword("not"), space).parse(input)
        val start = not?.nextInput ?: input
        val kind = (if (not == null) oneOf(some, every) else null)?.parse(start)
            ?: termExpr.map<_, ExprKind> { TermExpr(it) }.parse(start)
            ?: return@Parser null
        val with = if (kind.payload is SomeDecl) Output(emptyList(), kind.nextInput) else withs.parse(kind.nextInput)!!
        val loc = location(input.offset, with.nextInput.offset)
        val payload = if (not == null) kind.payload else Not(Expr(kind.payload, location = loc))
        Output(Expr(payload, with.payload, loc), with.nextInput)
    }
}
