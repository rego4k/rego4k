package rego4k.parser

import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.map
import parser4k.oneOf
import rego4k.values.Str
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.terms.at
import rego4k.parser.terms.infixTerm
import rego4k.parser.terms.term
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.dotKey
import rego4k.parser.grammar.keyEnd
import rego4k.parser.grammar.commaList
import rego4k.parser.grammar.identifier
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.parser.grammar.tokenAt
import rego4k.parser.grammar.token
import rego4k.optins.Rego4kVolatile

// The parts of a rule head. The rule parsers (Rule.kt) put them together into a [rego4k.ast.Head].

/**
 * The name of the rule, with an optional path: `p`, `p.q`, `p[x]`. As in OPA, a keyword can start a path: `if.q`.
 * As in OPA, a `.` or a `[` after the name starts a key, and the head fails if the key fails.
 */
@Rego4kVolatile val Grammar.headRef: Parser<Ref> by parser {
    val key = oneOf(
        inOrder(char('.'), located(dotKey.map { Scalar(Str(it)) })).map { (_, key) -> key },
        inOrder(char('['), space, term, space, keyEnd).map<_, Term> { (_, _, key, _, _) -> key },
    )
    val path = headPart(Parser { input ->
        val keys = mutableListOf<Term>()
        var cur = input
        while (src.getOrNull(cur.offset)?.let { it in ".[" } == true) {
            val k = key.parse(cur) ?: return@Parser null
            keys += k.payload
            cur = k.nextInput
        }
        Output(keys, cur)
    })
    Parser { input ->
        val name = atKeywordRefStart(identifier, input) ?: return@Parser null
        val after = name.nextInput.offset
        tokenAt(after)?.takeIf { it.removeSuffix(" token") in INFIX_OPERATORS }?.let { throw error(after, "unexpected $it") }
        val keys = path.parse(name.nextInput) ?: return@Parser null
        val head = Var(name.payload).at(location(input.offset, after))
        Output(Ref(head, keys.payload, location(input.offset, keys.nextInput.offset)), keys.nextInput)
    }
}

/**
 * The names of the tokens of the infix operators, except `=`. As in OPA (`parseHeadFinish`), such a token right after
 * the name of a rule, without whitespace, is an error: `x==` and `input<`.
 */
private val INFIX_OPERATORS = setOf("plus", "minus", "mul", "div", "rem", "and", "or", "equal", "neq", "gt", "gte", "lt", "lte")

/**
 * The parameters of a function: `(x, y)`, or null if no `(` comes after the head ref. As in OPA, the head fails if the
 * parameters fail.
 */
@Rego4kVolatile val Grammar.functionArgs: Parser<List<Term>?> by parser {
    val args = headPart(inOrder(char('('), space, commaList(term, ")"), space, token(")")).map { (_, _, args, _, _) -> args })
    Parser { input -> if (src.startsWith("(", input.offset)) args.parse(input) else Output(null, input) }
}

/** A part of a rule head after its name. If it fails, OPA's note is `expected rule head name`. */
private fun <T> Grammar.headPart(parser: Parser<T>): Parser<T> = noted(parser, "expected rule head name")

/** `:=` (true) or `=` (false), before the value of a rule. */
@Rego4kVolatile val Grammar.assignOperator: Parser<Boolean> by parser {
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

/**
 * `:= value` or `= value`: whether the operator is `:=`, and the value. If the value is not a term, [note] gives OPA's
 * note for the operator, or null if OPA has no note (in an `else` branch).
 */
@Rego4kVolatile fun Grammar.headValue(note: (assign: Boolean) -> String?): Parser<Pair<Boolean, Term>> = Parser { input ->
    val op = inOrder(space, assignOperator, space).parse(input) ?: return@Parser null
    val assign = op.payload.second
    val value = note(assign)?.let { noted(infixTerm, it) } ?: infixTerm
    value.parse(op.nextInput)?.let { Output(assign to it.payload, it.nextInput) }
}

/**
 * OPA's note if the value of a rule is not a term. [name] is the text of the head ref. The note depends on the operator
 * ([assign] is true for `:=`) and on the kind of the rule: a [function], a [default] rule or another rule.
 */
@Rego4kVolatile fun valueNote(name: String, assign: Boolean, function: Boolean, default: Boolean) = when {
    !assign -> "expected rule value term (e.g., $name[<nil>] = <VALUE> { ... })"
    function -> "expected function value term (e.g., $name(...) := <VALUE> { ... })"
    default -> "expected default rule value term (e.g., default $name := <VALUE>)"
    else -> "expected rule value term (e.g., $name := <VALUE> { ... })"
}
