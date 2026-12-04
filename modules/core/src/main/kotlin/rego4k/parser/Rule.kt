package rego4k.parser

import rego4k.ast.sources.Location

import parser4k.Input
import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.map
import rego4k.values.Bool
import rego4k.errors.RegoException
import rego4k.ast.Body
import rego4k.ast.Head
import rego4k.ast.Rule
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.Call
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.SetTerm
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.terms.text
import rego4k.ast.terms.typeName
import rego4k.ast.terms.relocated
import rego4k.ast.terms.at
import rego4k.ast.traversals.collectVars
import rego4k.parser.terms.infixTerm
import rego4k.ast.sources.Span
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.anyWord
import rego4k.parser.grammar.isReserved
import rego4k.parser.grammar.token
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.lineSpace
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.optins.Rego4kVolatile

/**
 * `default p := value`, `default f(x) := value`, or `default p` (the value is true).
 * As in OPA, the value cannot contain a var, a ref or a call, and the arguments must be different vars.
 */
@Rego4kVolatile val Grammar.defaultRule: Parser<Rule> by parser {
    Parser { input ->
        inOrder(keyword("default"), space).parse(input)?.let { checkKeywordRuleName(it.nextInput.offset, default = true) }
        val start = inOrder(keyword("default"), space, headRef, functionArgs).parse(input) ?: return@Parser null
        val (_, _, ref, parens) = start.payload
        val value = headValue { valueNote(ref.text(), it, function = !parens.isNullOrEmpty(), default = true) }.parse(start.nextInput)
        val out = value ?: start
        val loc = location(input.offset, out.nextInput.offset)
        val headStart = inOrder(keyword("default"), space).parse(input)!!.nextInput.offset
        val args = parens?.let(::functionArgsOrNull)
        val (assign, v) = value?.payload ?: (false to Scalar(Bool.TRUE).takeIf { ref.path.size != 1 || args != null })
        if (v == null) throw error(input.offset, "illegal default rule (must have a value)")
        notConstant(v)?.let { throw error(input.offset, "illegal default rule (value cannot contain ${it.typeName})") }
        val names = HashSet<String>()
        for (arg in args.orEmpty()) {
            if (arg !is Var) throw error(input.offset, "illegal default rule (arguments cannot contain ${arg.typeName})")
            if (!names.add(arg.name)) throw error(input.offset, "illegal default rule (arguments cannot be repeated ${arg.name})")
        }
        val head = Head(ref, args, key = null, value = v, assign = assign, location = location(headStart, out.nextInput.offset))
        Output(Rule.Default(head, location = loc, span = Span(input.offset, out.nextInput.offset)), out.nextInput)
    }
}

/**
 * Throws OPA's error if a keyword at [offset] is the name of a rule: `if := 1` or `default if := 1`.
 * As in OPA, a keyword is the name of a rule only if a token of [ruleNameFollowers] comes after it.
 * After `default` ([default] is true), each of these keywords is an error. A keyword before a `.` or a `[` starts a ref:
 * `if.q := 1`.
 */
@Rego4kVolatile fun Grammar.checkKeywordRuleName(offset: Int, default: Boolean) {
    val word = anyWord.parse(Input(src, offset)) ?: return
    if (!isReserved(word.payload) || src.getOrNull(word.nextInput.offset)?.let { it in ".[" } == true) return
    val followers = ruleNameFollowers[word.payload] ?: return
    val next = space.parse(word.nextInput)!!.nextInput
    // The parse forgets the failures of the look-ahead. They are not errors of OPA.
    if (default || followers.any { speculative { it.parse(next) } != null }) throw error(offset, "${word.payload} keyword cannot be used for rule name")
}

/**
 * For each keyword, the tokens after it that make it the name of a rule, as OPA lists them (`keywordRuleNameFollowers`).
 * `not (x)` is a negated group, and `package contains` and `import if.foo` are paths. `contains := 1` is a rule, and
 * [definedRules] rejects it.
 */
private val Grammar.ruleNameFollowers: Map<String, List<Parser<*>>> get() {
    val all = listOf(assignOperator, keyword("if"), keyword("contains"), token("("))
    val operator = listOf(assignOperator, keyword("if"), keyword("contains"))
    val path = listOf(assignOperator, token("("))
    return mapOf(
        "every" to all, "if" to all, "in" to all, "some" to all, "as" to all,
        "package" to path, "import" to path,
        "not" to operator, "and" to operator, "or" to operator,
        "contains" to listOf(keyword("if"), keyword("contains")),
    )
}

/** The arguments of a function, or null if the rule is not a function. As in OPA, `f() := 1` is not a function. */
private fun functionArgsOrNull(args: List<Term>): List<Term>? = args.ifEmpty { null }

/** The first var, ref or call in [t], outside comprehensions. */
private fun notConstant(t: Term): Term? = when (t) {
    is Var, is Ref, is Call -> t
    is ArrayTerm -> t.items.firstNotNullOfOrNull(::notConstant)
    is SetTerm -> t.items.firstNotNullOfOrNull(::notConstant)
    is ObjectTerm -> t.entries.firstNotNullOfOrNull { (k, v) -> notConstant(k) ?: notConstant(v) }
    else -> null
}

/**
 * A rule as a statement of a module, and the errors of OPA's checks of Rego v1 for the rule.
 * OPA gives these errors after the errors of all statements.
 */
@Rego4kVolatile class RuleStatement(val rule: Rule, val regoV1Errors: List<RegoException>)

/**
 * A rule that is not a default: `p := v if { ... }`, `p contains x if { ... }`, `f(x) := y if { ... }`, `p if { ... }`, ...
 * Each part of the head is optional, but the rule must have at least one of: arguments, `contains`, a value, a body.
 *
 * After a body, `else` branches or more bodies can come. Each more body makes a rule with the same head:
 * `p if { a } { b }` is the same as `p if { a }` and `p if { b }`. Thus this parser gives a list of rules.
 * As in OPA, a body in braces must come after `if`, except a body that comes after a body. A body without `if`, and
 * the name `contains`, are errors of OPA's checks of Rego v1 ([regoV1Errors]).
 */
@Rego4kVolatile val Grammar.definedRules: Parser<List<RuleStatement>> by parser {
    Parser { input ->
        val loc = location(input.offset)
        val ref = headRef.parse(input) ?: return@Parser null
        var cur = ref.nextInput
        val parens = (functionArgs.parse(cur) ?: return@Parser null).also { cur = it.nextInput }.payload
        val args = parens?.let(::functionArgsOrNull)
        val contains = inOrder(space, keyword("contains")).parse(cur)?.let { keyword ->
            if (parens != null) throw error(
                space.parse(cur)!!.nextInput.offset,
                "unexpected contains keyword: the contains keyword can only be used with multi-value rule definitions " +
                    "(e.g., ${src.substring(input.offset, ref.nextInput.offset)} contains <VALUE> { ... })",
            )
            val key = noted(infixTerm, "expected rule key term (e.g., ${ref.payload.text()} contains <VALUE> { ... })")
            inOrder(space, key).parse(keyword.nextInput)?.also { cur = it.nextInput }?.payload?.second
        }
        val value = (if (contains == null) headValue { valueNote(ref.payload.text(), it, function = args != null, default = false) }.parse(cur) else null)
            ?.also { cur = it.nextInput }?.payload
        val head = Head(ref.payload, args, key = contains, value = value?.second, assign = value?.first ?: false, location = location(input.offset, cur.offset))
        val kind = if (args != null) "function" else "rule"

        val body = ruleBody(afterTerm = value != null || contains != null).parse(cur)?.also { cur = it.nextInput }?.payload
        if (body == null) {
            // As in OPA, a rule without `contains` and without a body is a body statement. A `;` after it adds an expression to the body.
            if (contains == null && inOrder(lineSpace, char(';')).parse(cur) != null) return@Parser fail(cur, "rule")
            if (contains == null && value == null) {
                if (parens == null) return@Parser fail(cur, "rule")
                // As in OPA, a call without a value and a body is a body statement. It is a function only if the call is
                // the whole expression. Thus `f(1) < 2` is a body.
                if (speculative { expr.parse(input) }?.nextInput?.offset != cur.offset) return@Parser fail(cur, "rule")
                if (parens.isEmpty()) throw RegoException.parse(loc, "rule argument list must take at least one argument")
            }
            val rule = Rule.Defined(head, emptyList(), location = location(input.offset, cur.offset), span = Span(input.offset, cur.offset))
            return@Parser Output(listOf(RuleStatement(rule, regoV1Errors(head, kind, loc, body = null))), cur)
        }

        val elses = mutableListOf<Else>()
        // As in OPA, each `else` branch and each more body has new wildcards in the arguments, before the parser reads it.
        val elseArgs = mutableListOf<List<Term>?>()
        while (true) {
            val at = space.parse(cur)!!.nextInput
            if (atKeywordRefStart(keyword("else"), at) == null) break // `else.foo := 1` is a rule, as in OPA.
            if (head.ref.path.any { hasVars(it) }) throw error(at.offset, "else keyword cannot be used on rules with variables in head")
            if (contains != null) throw error(at.offset, "else keyword cannot be used on multi-value rules")
            elseArgs += head.args?.let(::newWildcards)
            val e = elseClause.parse(at) ?: return@Parser null
            elses += e.payload
            cur = e.nextInput
        }
        // As in OPA, the text of a rule and of an `else` branch goes to the end of the last `else` branch.
        val end = cur.offset
        // Each `else` branch is a rule with the same head and its own value (true if it has none) and body.
        val elseRule = elses.indices.reversed().fold(null as Rule.Defined?) { next, i ->
            val branch = elses[i]
            val (assign, v) = branch.value ?: (head.assign to Scalar(Bool.TRUE))
            val location = location(offset(branch.location), end)
            // As in OPA, each node of a body without braces has the location of the branch.
            val body = branch.body?.let { if (it.braces) it.body else it.body.map { e -> relocated(e, location) } }.orEmpty()
            Rule.Defined(head.copy(args = elseArgs[i], value = v, assign = assign, location = branch.head), body, elseRule = next, location = location)
        }
        val chained = mutableListOf<RuleStatement>()
        while (true) {
            val at = space.parse(cur)!!.nextInput
            val more = braceBody.parse(at) ?: break
            if (elseRule != null) throw error(at.offset, "expected else keyword")
            // The span of the first rule holds the source text of all the bodies. As in OPA, a more body has the `if` of the first body.
            // As in OPA, the head of a more body has the location of the body, except the ref of the head.
            val location = location(at.offset, more.nextInput.offset)
            val moreHead = head.copy(args = head.args?.let(::newWildcards)?.map { relocated(it, location) }, key = head.key?.let { relocated(it, location) }, value = head.value?.let { relocated(it, location) }, location = location)
            chained += RuleStatement(Rule.Defined(moreHead, more.payload, location = location), regoV1Errors(head, kind, location, body.copy(body = more.payload)))
            cur = more.nextInput
        }
        val first = Rule.Defined(head, body.body, elseRule = elseRule, location = location(input.offset, end), span = Span(input.offset, cur.offset))
        val errors = regoV1Errors(head, kind, loc, body) + elses.flatMap { regoV1Errors(head, kind, it.location, it.body) }
        Output(listOf(RuleStatement(first, errors)) + chained, cur)
    }
}

/**
 * OPA's errors of Rego v1 for a rule with the [head] at [location]: the name `contains`, and a [body] without `if`.
 * [kind] is `rule` or `function`, for the message.
 */
private fun regoV1Errors(head: Head, kind: String, location: Location, body: RuleBody?): List<RegoException> = listOfNotNull(
    RegoException.parse(location, "contains keyword cannot be used for rule name").takeIf { head.ref == Ref(Var("contains"), emptyList()) },
    RegoException.parse(location, "`if` keyword is required before $kind body").takeIf { body != null && !body.withIf },
)

/** [args] with a new wildcard in place of each argument that is a wildcard, as OPA's `genwildcard` makes it. */
private fun Grammar.newWildcards(args: List<Term>): List<Term> =
    args.map { if (it is Var && it.name.startsWith("\$_")) newWildcard().at(it.location) else it }

/** True if [t] has a var. */
private fun hasVars(t: Term): Boolean = HashSet<String>().also { collectVars(t, it, true) }.isNotEmpty()

/** The [body] of a rule, whether `if` comes before it ([withIf]), and whether braces hold it ([braces]). */
private data class RuleBody(val body: Body, val withIf: Boolean, val braces: Boolean = true)

/**
 * `if { ... }`, `if expression` or `{ ... }`. As in OPA, after a term ([afterTerm] is true: the value or the key of
 * the rule), `if` before a `.` or a `[` is the head of a ref: `p := 1` and `if["a"] := 2` are two rules.
 */
private fun Grammar.ruleBody(afterTerm: Boolean): Parser<RuleBody> = Parser { input ->
    val at = space.parse(input)!!.nextInput
    (if (afterTerm) atKeywordRefStart(keyword("if"), at) else keyword("if").parse(at))?.let { kw -> return@Parser inOrder(space, ifBody).map { (_, body) -> body }.parse(kw.nextInput) }
    braceBody.map { RuleBody(it, withIf = false) }.parse(at)
}

/**
 * The body after `if`. As in OPA, it is one expression, unless the expression is a set literal that starts with `{`.
 * Then the braces hold a body. Thus `if { a | b }` is a set comprehension, and `if { a }` is a body.
 */
private val Grammar.ifBody: Parser<RuleBody> by parser {
    Parser { input ->
        val braces = input.value.startsWith("{", input.offset)
        // OPA tries the braces as a set first. If they do not hold a set, the errors of the try are not errors of the body.
        val one = if (!braces) expr.parse(input) else speculative { expr.parse(input)?.takeUnless { (it.payload.kind as? TermExpr)?.term is SetTerm } }
        one?.let { Output(RuleBody(listOf(it.payload), withIf = true, braces = false), it.nextInput) }
            ?: braceBody.map { RuleBody(it, withIf = true) }.parse(input)
    }
}

/**
 * An `else` branch: an optional value (`:=` or `=`) and an optional body. [location] is the location of the `else`
 * keyword, as in OPA. [head] is the location of the head of the branch: `else`, and the value if the branch has one.
 */
private class Else(val value: Pair<Boolean, Term>?, val body: RuleBody?, val location: Location, val head: Location)

/** An `else` branch, which starts with the `else` keyword. As in OPA, it has a value, a body or both. */
private val Grammar.elseClause: Parser<Else> by parser {
    Parser { input ->
        val loc = location(input.offset)
        var cur: Input = keyword("else").parse(input)!!.nextInput
        val value = headValue { null }.parse(cur)?.also { cur = it.nextInput }
        // As in OPA, if the value after `:=` or `=` is not a term, the error is the error of the term.
        if (value == null && inOrder(space, assignOperator).parse(cur) != null) return@Parser null
        val body = ruleBody(afterTerm = value != null).parse(cur)?.also { cur = it.nextInput }
        if (value == null && body == null) {
            val at = space.parse(cur)!!.nextInput
            val found = if (at.offset >= src.length) "eof" else src.substring(at.offset).takeWhile { !it.isWhitespace() }
            throw error(at.offset, "unexpected $found token: expected else value term or rule body")
        }
        val headEnd = value?.nextInput?.offset ?: (input.offset + "else".length)
        Output(Else(value?.payload, body?.payload, loc, location(input.offset, headEnd)), cur)
    }
}
