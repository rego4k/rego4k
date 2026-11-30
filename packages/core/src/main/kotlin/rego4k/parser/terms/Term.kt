package rego4k.parser.terms

import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.oneOf
import rego4k.ast.terms.Term
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.parser.grammar.token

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
 */
internal val Grammar.term: Parser<Term> by parser { binaryOperators(comparison, listOf("in" to "internal.member_2")) }
internal val Grammar.comparison: Parser<Term> by parser {
    binaryOperators(union, listOf("==" to "equal", "!=" to "neq", "<=" to "lte", ">=" to "gte", "<" to "lt", ">" to "gt"))
}
internal val Grammar.union: Parser<Term> by parser { binaryOperators(intersection, listOf("|" to "or")) }
internal val Grammar.intersection: Parser<Term> by parser { binaryOperators(sum, listOf("&" to "and")) }
internal val Grammar.sum: Parser<Term> by parser { binaryOperators(product, listOf("+" to "plus", "-" to "minus")) }
internal val Grammar.product: Parser<Term> by parser { binaryOperators(unary, listOf("*" to "mul", "/" to "div", "%" to "rem")) }

/** A term with no operators and no suffixes. */
internal val Grammar.primary: Parser<Term> by parser { oneOf(templateString, scalar, variable, brackets, braces, parens) }

/** `(t)`, or `(k, v in xs)`. */
private val Grammar.parens: Parser<Term> by parser {
    Parser { input ->
        val open = inOrder(char('('), space).parse(input) ?: return@Parser fail(input, "'('")
        val first = term.parse(open.nextInput) ?: return@Parser null
        var t = first.payload
        var cur = first.nextInput
        inOrder(space, char(','), space, term).parse(cur)?.let { out ->
            val (_, _, _, right) = out.payload
            keyValueMembership(t, right, location(input.offset))?.let { t = it; cur = out.nextInput }
        }
        val close = inOrder(space, token(")")).parse(cur) ?: return@Parser null
        Output(t, close.nextInput)
    }
}
