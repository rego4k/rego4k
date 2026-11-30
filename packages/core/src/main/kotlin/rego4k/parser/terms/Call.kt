package rego4k.parser.terms

import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.oneOf
import parser4k.str
import rego4k.values.Num
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.sources.Location
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.lineSpace
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space

// Operators. Each operator becomes a [Call] of the builtin with the operator's name: `a + b` is `plus(a, b)`.
// The precedence levels are in Term.kt. Calls with arguments, `f(x)`, are suffixes (Ref.kt).

/** A call of the operator or function [op]. */
internal fun call(op: String, args: List<Term>, location: Location?) = Call(Ref(Var(op), emptyList()), args, location)

/**
 * One precedence level of binary operators: [operand], then zero or more `operator operand`, left associative.
 * [operators] maps each operator symbol to the name of its builtin. Try a longer symbol before its prefix (`<=` before `<`).
 * The operator must be on the same line as its left operand.
 */
internal fun Grammar.binaryOperators(operand: Parser<Term>, operators: List<Pair<String, String>>): Parser<Term> = Parser { input ->
    val first = operand.parse(input) ?: return@Parser null
    var left = first.payload
    var cur = first.nextInput
    next@ while (true) {
        val at = lineSpace.parse(cur)!!.nextInput
        for ((symbol, name) in operators) {
            val op = (if (symbol.first().isLetter()) keyword(symbol) else str(symbol)).parse(at) ?: continue
            val afterOp = op.nextInput
            if (symbol == "|" && afterOp.offset < afterOp.value.length && afterOp.value[afterOp.offset] == '|') continue // `||` is not `|`
            val right = inOrder(space, operand).parse(afterOp) ?: continue
            left = call(name, listOf(left, right.payload.second), location(at.offset))
            cur = right.nextInput
            continue@next
        }
        break
    }
    Output(left, cur)
}

/** `-x`. A negative number literal stays a number. Otherwise the parser makes `minus(0, x)`. */
internal val Grammar.unary: Parser<Term> by parser {
    oneOf(
        postfixTerm,
        Parser { input ->
            inOrder(char('-'), postfixTerm).parse(input)?.let { out ->
                val t = out.payload.second
                val negated = if (t is Scalar && t.value is Num) Scalar(Num(t.value.value.negate()))
                else call("minus", listOf(Scalar(Num.ZERO), t), location(input.offset))
                Output(negated, out.nextInput)
            }
        },
    )
}

/**
 * `k, v in xs` as one term: `internal.member_3(k, v, xs)`. [left] is the term before the comma, and
 * [right] is the term after it, which the parser read as `v in xs`. Returns null if [right] is not an `in` term.
 */
internal fun keyValueMembership(left: Term, right: Term, location: Location?): Call? =
    if (right is Call && right.opName == "internal.member_2") call("internal.member_3", listOf(left) + right.args, location)
    else null
