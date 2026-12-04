package rego4k.parser.terms

import java.nio.CharBuffer
import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.oneOf
import parser4k.with
import rego4k.ast.terms.Term
import rego4k.ast.terms.at
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.parser.grammar.token
import rego4k.optins.Rego4kVolatile

/**
 * A term, with all its operators. The precedence levels, from the lowest:
 *
 * | Level | Operators | Builtins |
 * |---|---|---|
 * | [term] | `in` | `internal.member_2` |
 * | [comparison] | `==` `!=` `<=` `>=` `<` `>` | `equal` `neq` `lte` `gte` `lt` `gt` |
 * | [union] | `\|` | `or` |
 * | [intersection] | `&` | `and` |
 * | [sum] | `+` `-` | `plus` `minus` |
 * | [product] | `*` `/` `%` | `mul` `div` `rem` |
 * | [unary] | `-x` | `minus` |
 *
 * `=` and `:=` are not term operators: they make a unification expression (see `exprkinds/TermExpr.kt`).
 * The items of a collection and the arguments of a call are [term]s. In other places, the parser reads an [infixTerm].
 */
@Rego4kVolatile val Grammar.term: Parser<Term> by parser { binaryOperators(comparison, listOf("in" to "internal.member_2")) }

/**
 * A [term], or `k, v in xs` (`internal.member_3`). More `in` operators can come after it: `k, v in xs in ys`.
 * OPA's parser reads this term (`parseTermInfixCall`) in each place, except the items of a collection and the arguments of a call.
 */
@Rego4kVolatile val Grammar.infixTerm: Parser<Term> by parser {
    binaryOperators(keyValueMembership, comparison, listOf("in" to "internal.member_2"))
}

/**
 * `k, v in xs` as one term: `internal.member_3(k, v, xs)`. If no `, v in xs` comes after the first term, only the first term.
 * As in OPA, the parser forgets the failures of its try to read `, v in xs`. If only the `in` is missing, each term of
 * the try is complete, and the parse keeps the terms in the cache. Thus the try takes linear time in a nesting such as
 * `[x | [x | 1, 1], 1]`.
 */
private val Grammar.keyValueMembership: Parser<Term> by parser {
    val value = inOrder(space, char(','), space, comparison)
    val inKeyword = inOrder(space, keyword("in"), space)
    Parser { input ->
        val key = comparison.parse(input) ?: return@Parser null
        if (!src.startsWith(",", space.parse(key.nextInput)!!.nextInput.offset)) return@Parser key
        var inMissing = false
        val more = speculative({ !inMissing }) {
            value.parse(key.nextInput)?.let { v ->
                val afterIn = inKeyword.parse(v.nextInput) ?: return@speculative null.also { inMissing = true }
                val inAt = space.parse(v.nextInput)!!.nextInput.offset
                comparison.parse(afterIn.nextInput)?.let { xs -> Output(Triple(v.payload.val4, xs.payload, location(inAt, inAt + "in".length)), xs.nextInput) }
            }
        } ?: return@Parser key
        val args = listOf(key.payload, more.payload.first, more.payload.second)
        Output(call("internal.member_3", args, location(input.offset, more.nextInput.offset), more.payload.third), more.nextInput)
    }
}
@Rego4kVolatile val Grammar.comparison: Parser<Term> by parser {
    binaryOperators(union, listOf("==" to "equal", "!=" to "neq", "<=" to "lte", ">=" to "gte", "<" to "lt", ">" to "gt"))
}
@Rego4kVolatile val Grammar.union: Parser<Term> by parser { binaryOperators(intersection, listOf("|" to "or")) }
@Rego4kVolatile val Grammar.intersection: Parser<Term> by parser { binaryOperators(sum, listOf("&" to "and")) }
@Rego4kVolatile val Grammar.sum: Parser<Term> by parser { binaryOperators(product, listOf("+" to "plus", "-" to "minus")) }
@Rego4kVolatile val Grammar.product: Parser<Term> by parser { binaryOperators(unary, listOf("*" to "mul", "/" to "div", "%" to "rem")) }

/** A term with no operators and no suffixes. */
@Rego4kVolatile val Grammar.primary: Parser<Term> by parser {
    oneOf(located(templateString), located(scalar), variable, located(brackets).with(enclosedTerms), located(braces).with(enclosedTerms), parens.with(enclosedTerms))
}

/** `(t)`, or `(k, v in xs)`. As in OPA, if no `)` comes after the term, the error is "non-terminated expression". */
private val Grammar.parens: Parser<Term> by parser {
    val open = inOrder(char('('), space, infixTerm, space)
    Parser { input ->
        val inner = open.parse(input) ?: return@Parser null
        // As in OPA, the term keeps its row and its column, and its text includes the parentheses.
        token(")").parse(inner.nextInput)?.let { Output(inner.payload.val3.let { t -> t.at(t.location?.copy(text = CharBuffer.wrap(src, input.offset, it.nextInput.offset))) }, it.nextInput) }
            ?: failWith(inner.nextInput.offset, "non-terminated expression")
    }
}
