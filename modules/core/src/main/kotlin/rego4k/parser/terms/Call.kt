package rego4k.parser.terms

import java.nio.CharBuffer
import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.oneOf
import parser4k.str
import rego4k.values.Num
import rego4k.values.Str
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.sources.Location
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.optins.Rego4kVolatile

// Operators. Each operator becomes a [Call] of the builtin with the operator's name: `a + b` is `plus(a, b)`.
// The precedence levels are in Term.kt. Calls with arguments, `f(x)`, are suffixes (Ref.kt).

/**
 * A call of the operator or function [op]. The ref of the operator has the location [operator] of its token, as in OPA.
 * As in OPA, a name with dots is a ref with string keys: `internal.member_2` is `internal["member_2"]`.
 */
@Rego4kVolatile fun call(op: String, args: List<Term>, location: Location?, operator: Location? = null): Call {
    val names = op.split('.')
    return Call(Ref(Var(names[0], operator), names.drop(1).map { Scalar(Str(it), operator) }, operator), args, location)
}

/** One precedence level of binary operators, where the first operand is an [operand] too. */
@Rego4kVolatile fun Grammar.binaryOperators(operand: Parser<Term>, operators: List<Pair<String, String>>): Parser<Term> =
    binaryOperators(operand, operand, operators)

/**
 * One precedence level of binary operators: [firstOperand], then zero or more `operator operand`, left associative.
 * [operators] maps each operator symbol to the name of its builtin. Try a longer symbol before its prefix (`<=` before `<`).
 * As in OPA, a newline before the operator does not end the term: `1\n- 1` is `minus(1, 1)`.
 */
@Rego4kVolatile fun Grammar.binaryOperators(
    firstOperand: Parser<Term>,
    operand: Parser<Term>,
    operators: List<Pair<String, String>>,
): Parser<Term> = Parser { input ->
    val first = firstOperand.parse(input) ?: return@Parser null
    var left = first.payload
    var cur = first.nextInput
    next@ while (true) {
        val at = space.parse(cur)!!.nextInput
        for ((symbol, name) in operators) {
            val op = (if (symbol.first().isLetter()) keyword(symbol) else str(symbol)).parse(at) ?: continue
            // As in OPA, a keyword before a `.` or a `[` is the head of a ref: `x\nin.foo` is not `x in .foo`.
            if (symbol.first().isLetter() && src.getOrNull(op.nextInput.offset)?.let { it in ".[" } == true) continue
            val afterOp = op.nextInput
            if (symbol == "|" && afterOp.offset < afterOp.value.length && afterOp.value[afterOp.offset] == '|') continue // `||` is not `|`
            // As in OPA, if the operand fails, the term is the first operand. The error of the operand stays, and the
            // parse continues at the token of the error.
            val right = inOrder(space, operand).parse(afterOp)
            if (right == null) {
                keepError(afterOp.offset)?.let { cur = it }
                break@next
            }
            cur = right.nextInput
            // As in OPA, the call has the row and the column of its first operand, which can be in parentheses.
            val callLocation = (left.location ?: location(input.offset)).copy(text = CharBuffer.wrap(src, input.offset, cur.offset))
            left = call(name, listOf(left, right.payload.second), callLocation, location(at.offset, afterOp.offset))
            continue@next
        }
        break
    }
    Output(left, cur)
}

/**
 * `-1` or `-x`. As in OPA, whitespace can come after the `-`, and only a number or a ref that starts with a var
 * can come after it. A negative number is a number literal: `- 1` is `-1`. Its location starts at the `-`. For a ref,
 * the parser makes `minus(0, x)`.
 *
 * At the end of the source, this parser records its failure for the error message. parser4k's `oneOf` does not try its
 * parsers there, so they record no failure.
 */
@Rego4kVolatile val Grammar.unary: Parser<Term> by parser {
    val unary = oneOf(
        postfixTerm,
        Parser { input ->
            val minus = inOrder(char('-'), space).parse(input) ?: return@Parser null
            number.parse(minus.nextInput)?.let { out ->
                val n = (out.payload as Scalar).value as Num
                return@Parser Output(Scalar(Num(n.value.negate(), "-${n.text}"), location(input.offset, out.nextInput.offset)), out.nextInput)
            }
            if (variable.parse(minus.nextInput) == null) {
                note(minus.nextInput.offset, "expected number")
                return@Parser fail(minus.nextInput, "number")
            }
            postfixTerm.parse(minus.nextInput)?.let { out ->
                // As in OPA, the zero has the location of the `-`, and the operator has no location.
                val minusLocation = location(input.offset, input.offset + 1)
                Output(call("minus", listOf(Scalar(Num.ZERO, minusLocation), out.payload), location(input.offset, out.nextInput.offset)), out.nextInput)
            }
        },
    )
    Parser { input -> if (input.offset == src.length) fail(input, "term") else unary.parse(input) }
}
