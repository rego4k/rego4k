package rego4k.parser.exprkinds

import parser4k.Input
import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.oneOf
import parser4k.ref
import rego4k.ast.Expr
import rego4k.ast.With
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.TermExpr
import rego4k.parser.body
import rego4k.parser.withs
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.parser.grammar.token
import rego4k.optins.Rego4kVolatile

// The grammar of an expression when the module enables `and` and `or` (see `Grammar.logicOps`).
// Precedence, from the lowest: `or`, `and`, `not`. Parentheses group. `{ ... }` is a [Block] operand.

/**
 * An expression with `and`, `or` and `not`, then zero or more `with` clauses.
 * As in OPA, `some` and `every` cannot be operands of `and`, `or` and `not`. They can only be a whole expression.
 */
@Rego4kVolatile val Grammar.logicExpr: Parser<Expr> by parser {
    val quantifier = oneOf(some, every)
    Parser { input ->
        val e = quantifier.parse(input)?.let { Output(Expr(it.payload, location = location(input.offset, it.nextInput.offset)), it.nextInput) }
            ?: orExpr.parse(input) ?: return@Parser null
        // As in OPA, `some x` without `in` cannot have `with` modifiers.
        val w = if (e.payload.kind is SomeDecl) Output(emptyList(), e.nextInput) else withs.parse(e.nextInput)!!
        val location = location(input.offset, w.nextInput.offset)
        val out = withWiths(e.payload, w.payload).copy(location = location)
        // As in OPA, the operand of a `not` without braces has the location of the whole expression.
        val not = out.kind as? Not
        Output(if (not != null && not.expr.kind !is Block) out.copy(kind = Not(not.expr.copy(location = location))) else out, w.nextInput)
    }
}

// After `and` or `or`, a `{` always starts a block operand, not a set literal.
private val Grammar.orExpr: Parser<Expr> by parser { logicChain(ref { andExpr }, ref { andExprAfterOperator }, "or", Logic::Or) }
private val Grammar.andExpr: Parser<Expr> by parser { logicChain(ref { firstOperand }, ref { blockOperand }, "and", Logic::And) }
private val Grammar.andExprAfterOperator: Parser<Expr> by parser { logicChain(ref { blockOperand }, ref { blockOperand }, "and", Logic::And) }

/** The first operand of an expression. A `{` here starts a block only if `and` or `or` comes after the block. */
private val Grammar.firstOperand: Parser<Expr> by parser { operand(blockOnly = false) }

/** An operand after `not`, `and` or `or`. A `{` here always starts a block. */
private val Grammar.blockOperand: Parser<Expr> by parser { operand(blockOnly = true) }

/** [first], then zero or more `word operand`, left associative. Each step makes a [Logic] expression with [logic]. */
private fun Grammar.logicChain(first: Parser<Expr>, operand: Parser<Expr>, word: String, logic: (Expr, Expr) -> Logic): Parser<Expr> =
    Parser { input ->
        val start = first.parse(input) ?: return@Parser null
        var left = start.payload
        var cur = start.nextInput
        while (true) {
            val op = inOrder(space, keyword(word), space).parse(cur) ?: break
            val right = operand.parse(op.nextInput) ?: return@Parser fail(op.nextInput, "expression")
            left = Expr(logic(left, right.payload), location = location(input.offset, right.nextInput.offset))
            cur = right.nextInput
        }
        Output(left, cur)
    }

/**
 * One operand: `not operand`, a block `{ ... }`, a term expression, or `( expression )`.
 * If [blockOnly] is false, a `{` starts a block only if `and` or `or` comes after it. Otherwise it is a set or an object.
 */
private fun Grammar.operand(blockOnly: Boolean): Parser<Expr> = Parser { input ->
    inOrder(keyword("not"), space).parse(input)?.let { not ->
        val inner = negatedOperand.parse(not.nextInput) ?: return@Parser fail(not.nextInput, "expression")
        return@Parser Output(Expr(Not(inner.payload), location = location(input.offset, inner.nextInput.offset)), inner.nextInput)
    }
    groupOrTermExpr(blockOnly, groups = true).parse(input)
}

/**
 * The operand after `not`. As in OPA, it cannot be `not`, `some` or `every`.
 * It can be a block or a group only if the module enables `not { }` (see [Grammar.notBodies]).
 * If not, `not { input.x }` negates a set. Braces with a `[` or a `.` directly after them are a term: `not {"a"}["b"]`
 * negates a ref into a set.
 */
private val Grammar.negatedOperand: Parser<Expr> by parser {
    Parser { input -> groupOrTermExpr(blockOnly = true, groups = notBodies, isBlock = { end -> end.value.getOrNull(end.offset) !in setOf('[', '.') }).parse(input) }
}

/**
 * A block `{ ... }` or a group `( expression )` if [groups] is true, or a term expression. For [blockOnly], see [operand].
 * [isBlock] gets the input after the braces, and is false if they are a part of a term.
 */
private fun Grammar.groupOrTermExpr(blockOnly: Boolean, groups: Boolean, isBlock: (Input) -> Boolean = { true }): Parser<Expr> = Parser { input ->
    val c = input.value.getOrNull(input.offset)
    if (groups && c == '{') {
        val braces = inOrder(char('{'), space, body, space, token("}"))
        // As in OPA, if no `and` or `or` comes after the first operand, the parse forgets the failures of the try of a block.
        val block = if (blockOnly) braces.parse(input)?.takeIf { isBlock(it.nextInput) } else speculative { braces.parse(input)?.takeIf { followedByLogicOperator(it.nextInput) } }
        block?.let {
            val (_, _, body, _, _) = it.payload
            return@Parser Output(Expr(Block(body), location = location(input.offset, it.nextInput.offset)), it.nextInput)
        }
    }
    termExpr.parse(input)?.let { return@Parser Output(Expr(TermExpr(it.payload), location = location(input.offset, it.nextInput.offset)), it.nextInput) }
    if (groups && c == '(') {
        inOrder(char('('), space, orExpr, withs, space, token(")")).parse(input)?.let { group ->
            val (_, _, e, with, _, _) = group.payload
            return@Parser Output(withWiths(e, with), group.nextInput)
        }
    }
    null
}

private fun Grammar.followedByLogicOperator(input: Input): Boolean {
    val at = space.parse(input)!!.nextInput
    return keyword("and").parse(at) != null || keyword("or").parse(at) != null
}

/** [e] with the `with` clauses [with]. If [e] already has `with` clauses, a block holds [e], and the block gets [with]. */
private fun withWiths(e: Expr, with: List<With>): Expr =
    if (with.isEmpty()) e else if (e.with.isEmpty()) e.copy(with = with) else Expr(Block(listOf(e)), with = with, location = e.location)
