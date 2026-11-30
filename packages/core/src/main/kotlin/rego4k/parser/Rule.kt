package rego4k.parser

import rego4k.ast.sources.Location

import parser4k.Output
import parser4k.Parser
import parser4k.inOrder
import parser4k.map
import parser4k.oneOf
import parser4k.optional
import rego4k.values.Bool
import rego4k.errors.RegoException
import rego4k.ast.Body
import rego4k.ast.Head
import rego4k.ast.Rule
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.SetTerm
import rego4k.ast.terms.Term
import rego4k.parser.terms.term
import rego4k.ast.sources.Span
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.lineSpace
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space

/** `default p := value`, or `default f(x) := value`. */
internal val Grammar.defaultRule: Parser<Rule> by parser {
    Parser { input ->
        val out = inOrder(keyword("default"), space, headRef, optional(functionArgs), headValue).parse(input) ?: return@Parser null
        val (_, _, ref, args, value) = out.payload
        val (assign, v) = value
        val span = Span(input.offset, out.nextInput.offset)
        val head = Head(ref, args?.let(::functionArgsOrNull), key = null, value = v, assign = assign)
        Output(Rule.Default(head, location = location(input.offset), span = span), out.nextInput)
    }
}

/** The arguments of a function, or null if the rule is not a function. As in OPA, `f() := 1` is not a function. */
private fun functionArgsOrNull(args: List<Term>): List<Term>? = args.ifEmpty { null }

/**
 * A rule with a body: `p := v if { ... }`, `p contains x if { ... }`, `f(x) := y if { ... }`, `p if { ... }`, ...
 * Each part of the head is optional, but the rule must have at least one of: arguments, `contains`, a value, a body.
 * `else` branches can come after the rule.
 */
internal val Grammar.definedRule: Parser<Rule> by parser {
    Parser { input ->
        val loc = location(input.offset)
        val ref = headRef.parse(input) ?: return@Parser null
        var cur = ref.nextInput
        val parens = functionArgs.parse(cur)?.also { cur = it.nextInput }
        val contains = inOrder(space, keyword("contains"), space, term).parse(cur)?.also { cur = it.nextInput }
        val value = headValue.parse(cur)?.also { cur = it.nextInput }
        val body = ruleBody.parse(cur)?.also { cur = it.nextInput }
        if (contains == null && value == null && body == null) {
            if (parens == null) return@Parser fail(cur, "rule")
            if (parens.payload.isEmpty()) throw RegoException.parse(loc, "rule argument list must take at least one argument")
        }
        val args = parens?.payload?.let(::functionArgsOrNull)
        val elses = mutableListOf<Else>()
        while (true) {
            val e = elseClause.parse(cur) ?: break
            elses += e.payload
            cur = e.nextInput
        }

        val head = Head(
            ref = ref.payload,
            args = args,
            key = contains?.payload?.let { (_, _, _, key) -> key },
            value = value?.payload?.second,
            assign = value?.payload?.first ?: false,
        )
        // Each `else` branch is a rule with the same head and its own value (true if it has none) and body.
        val elseRule = elses.foldRight(null as Rule.Defined?) { branch, next ->
            val (assign, v) = branch.value ?: (false to Scalar(Bool.TRUE))
            Rule.Defined(head.copy(value = v, assign = assign), branch.body, elseRule = next, location = branch.location)
        }
        Output(Rule.Defined(head, body?.payload ?: emptyList(), elseRule = elseRule, location = loc, span = Span(input.offset, cur.offset)), cur)
    }
}

/** `if { ... }`, `if expression`, or `{ ... }` on the same line. */
private val Grammar.ruleBody: Parser<Body> by parser {
    oneOf(
        inOrder(space, keyword("if"), space, ifBody).map { (_, _, _, body) -> body },
        inOrder(lineSpace, braceBody).map { (_, body) -> body },
    )
}

/**
 * The body after `if`. As in OPA, it is one expression, unless the expression is a set literal that starts with `{`.
 * Then the braces hold a body. Thus `if { a | b }` is a set comprehension, and `if { a }` is a body.
 */
private val Grammar.ifBody: Parser<Body> by parser {
    Parser { input ->
        val one = expr.parse(input)?.takeUnless { input.value.startsWith("{", input.offset) && (it.payload.kind as? TermExpr)?.term is SetTerm }
        one?.let { Output(listOf(it.payload), it.nextInput) } ?: braceBody.parse(input)
    }
}

/** An `else` branch: an optional value (`:=` or `=`) and an optional body. */
/** An `else` branch. [location] is the location of the `else` keyword, as in OPA. */
private class Else(val value: Pair<Boolean, Term>?, val body: Body, val location: Location)

private val Grammar.elseClause: Parser<Else> by parser {
    Parser { input ->
        val e = inOrder(space, keyword("else")).parse(input) ?: return@Parser null
        var cur = e.nextInput
        val value = headValue.parse(cur)?.also { cur = it.nextInput }
        val body = ruleBody.parse(cur)?.also { cur = it.nextInput }
        val at = space.parse(input)!!.nextInput.offset
        Output(Else(value?.payload, body?.payload ?: emptyList(), location(at)), cur)
    }
}
