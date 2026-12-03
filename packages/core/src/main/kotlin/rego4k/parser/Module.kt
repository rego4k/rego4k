package rego4k.parser

import rego4k.ast.Expr
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.terms.text
import rego4k.ast.terms.typeName
import rego4k.errors.RegoException
import rego4k.values.Str
import parser4k.Input
import parser4k.Output
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.map
import parser4k.oneOf
import parser4k.zeroOrMore
import rego4k.builtins.contexts.PureBuiltinContext
import rego4k.ast.Import
import rego4k.ast.annotations.Annotation
import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.parser.terms.term
import rego4k.ast.sources.Location
import rego4k.ast.sources.Span
import rego4k.parser.grammar.Annotations
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.RegoParser
import rego4k.parser.grammar.anyWord
import rego4k.parser.grammar.dotKey
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.lineSpace
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.parser.grammar.token
import rego4k.parser.grammar.tokenAt
import rego4k.parser.grammar.keyEnd
import rego4k.parser.grammar.commaList
import rego4k.parser.terms.infixTerm

/**
 * Parses the source text as a module: `package`, then imports and rules. If [context] is not null, the `# METADATA` blocks
 * become annotations (see [rego4k.parser.grammar.RegoParser.parseModule]). If it is null, the blocks stay comments.
 */
internal fun Grammar.parseModule(context: PureBuiltinContext?): Module {
    val start = space.parse(Input(src, if (src.startsWith('\uFEFF')) 1 else 0))!!.nextInput
    // As in OPA, the first statement is a statement too, so a keyword at its start cannot be the name of a rule: `package := 1`.
    checkKeywordRuleName(start.offset, default = false)
    // As in OPA, `package` before a `.` or a `[` is the head of a ref, not a package: `package.x := 1`.
    val packageKeyword = keyword("package").parse(start)
    if (packageKeyword == null || src.getOrNull(packageKeyword.nextInput.offset)?.let { it in ".[" } == true) missingPackage(start.offset)
    var packageSpan: Span? = null
    val pkg = Parser { input ->
        packageDecl.parse(input)?.also { packageSpan = Span(input.offset, it.nextInput.offset) }
    }
    val (ref, statements) = parseAll(inOrder(pkg, zeroOrMore(inOrder(space, statement).map { (_, s) -> s }))).let { (ref, s) -> ref to s.flatten() }
    statementErrors(statements)?.let { throw it }
    val nodes = statements.map { (it as? RuleStatement)?.rule ?: it }
    // A rule of a more body has no span and no annotations. The block above the statement belongs to the first rule.
    val annotations: Map<Any, List<Annotations.Block>> = context?.let { annotations(listOf(packageSpan!!) + nodes.filter { it !is Rule || it.span != null }, it) } ?: emptyMap()
    return Module(
        pkg = ref,
        imports = nodes.filterIsInstance<Import>(),
        rules = nodes.filterIsInstance<Rule>().map { r -> annotations[r]?.let { withAnnotations(r, it.map { b -> annotation(b, "rule") }) } ?: r },
        annotations = annotations[packageSpan!!].orEmpty().map { annotation(it, "package") },
        packageSpan = packageSpan,
        comments = commentList(),
    )
}

/**
 * Throws OPA's error for a module that does not start with `package`. The first statement starts at [first].
 * As in OPA, a module without statements is empty. If the statements have a parse error, that error comes first.
 * If not, the error is "package expected", then the errors of the statements after the first statement ([statementErrors]).
 */
private fun Grammar.missingPackage(first: Int): Nothing {
    if (first >= src.length) throw RegoException.parse(Location(file, 0, 0), "empty module")
    val statements = parseAll(zeroOrMore(inOrder(space, statement).map { (_, s) -> s })).flatten()
    throw RegoException.parse(location(first), "package expected").with(statementErrors(statements.drop(1))?.errors.orEmpty())
}

/**
 * A statement that OPA reads, but that cannot be in a module: a body, or a `package` after the first statement.
 * OPA gives its [error] after it reads all the statements, without the line of the source. OPA makes a rule of some
 * bodies. Then the [error] is null, and the rule fails OPA's checks of Rego v1 ([regoV1Errors]).
 */
private class Misplaced(val error: RegoException?, val regoV1Errors: List<RegoException> = emptyList())

/**
 * OPA's errors for the [statements] of a module as one exception, or null if there are none. First come the errors of
 * the [Misplaced] statements. Then come the errors of OPA's checks of Rego v1, in the order of the rules.
 */
private fun statementErrors(statements: List<Any>): RegoException? {
    val regoV1Errors = statements.flatMap {
        when (it) {
            is RuleStatement -> it.regoV1Errors
            is Misplaced -> it.regoV1Errors
            else -> emptyList()
        }
    }
    val errors = statements.filterIsInstance<Misplaced>().mapNotNull { it.error } + regoV1Errors
    return errors.firstOrNull()?.with(errors.drop(1))
}

/** `package` after the first statement. */
private val Grammar.misplacedPackage: Parser<Misplaced> by parser {
    Parser { input -> packageDecl.parse(input)?.let { Output(Misplaced(RegoException.parse(location(input.offset), "unexpected package")), it.nextInput) } }
}

/** A body as a statement: expressions with `;` between them. OPA cannot make a rule of it in a module of Rego v1. */
private val Grammar.bodyStatement: Parser<Misplaced> by parser {
    Parser { input ->
        inOrder(expr, zeroOrMore(inOrder(lineSpace, char(';'), space, expr).map { (_, _, _, e) -> e })).parse(input)?.let {
            val (first, more) = it.payload
            Output(bodyStatement(listOf(first) + more, location(input.offset)), it.nextInput)
        }
    }
}

/** OPA's errors for a [body] as a statement of a module at [location]: the error of `ParseRuleFromBody`, or of the checks of Rego v1. */
private fun bodyStatement(body: List<Expr>, location: Location): Misplaced {
    fun error(message: String) = Misplaced(RegoException.parse(location, message))
    val e = body.singleOrNull() ?: return error("multiple expressions cannot be used for rule head")
    if (e.with.isNotEmpty()) return error("expressions using with keyword cannot be used for rule head")
    return when (val kind = e.kind) {
        is Not -> error("negated expressions cannot be used for rule head")
        is SomeDecl, is SomeIn -> error("'some' declarations cannot be used for rule head")
        is TermExpr -> termStatement(kind.term, location)
        else -> error("expression cannot be used for rule head")
    }
}

/**
 * OPA's errors for a term as a statement at [location]. A ref with two keys or more is a rule without a value. A ref with
 * one key is a partial set rule without `contains`, and its name can be a keyword. `input` and `data` are refs without
 * keys. An operator is a call of a builtin.
 */
private fun termStatement(t: Term, location: Location): Misplaced {
    fun error(message: String) = Misplaced(RegoException.parse(location, message))
    fun rule(messages: List<String>) = Misplaced(null, messages.map { RegoException.parse(location, it) })
    return when {
        t is Call && (t.opName == "eq" || t.opName == "assign") -> error("${t.args[0].typeName} cannot be used for rule name")
        t is Call -> error("rule name conflicts with built-in function")
        t is Ref && t.path.size >= 2 -> if (t.head is Var) rule(listOf("rule must have value assignment and/or body declaration")) else error("invalid rule head: ${t.text()}")
        t is Ref -> rule(listOfNotNull(t.head.text().takeIf { it in RegoParser.KEYWORDS }?.let { "$it keyword cannot be used for rule name" }, "`contains` keyword is required for partial set rules"))
        t is Var && t.name in setOf("input", "data") -> error("refs cannot be used for rule head")
        else -> error("${t.typeName} cannot be used for rule name")
    }
}

/**
 * The `# METADATA` blocks of each statement: the package [Span], an [Import] or a [Rule].
 * As in OPA, a block belongs to the first statement below its first row. A statement can have more than one block.
 * As each parse error, an error in the YAML of a block has the line of the source and a `^` below the error.
 * As in OPA, an error of the scope of a block does not have them.
 */
private fun Grammar.annotations(statements: List<Any>, context: PureBuiltinContext): Map<Any, List<Annotations.Block>> {
    val rows = statements.map { location(it.start()).row }
    val out = HashMap<Any, MutableList<Annotations.Block>>()
    val blocks = try {
        Annotations.blocks(commentList(), context)
    } catch (e: RegoException) {
        throw error(offset(e.location!!), e.message)
    }
    for (block in blocks) {
        val statement = statements.getOrNull(rows.indexOfFirst { it > block.location.row })
        Annotations.checkScope(block, statement?.let { statementName(it) })
        out.getOrPut(statement!!) { mutableListOf() } += block
    }
    return out
}

private fun Any.start(): Int = when (this) {
    is Span -> start
    is Import -> span!!.start
    else -> (this as Rule).span!!.start
}

private fun statementName(statement: Any) = when (statement) {
    is Span -> "package"
    is Import -> "import"
    else -> "rule"
}

/**
 * `package a.b.c` or `package a["b"].c`. As in OPA, each part of the path can be a keyword: `package if`.
 * A `-` cannot come after the package ([endedBeforeMinus]).
 */
private val Grammar.packageDecl: Parser<Ref> by parser {
    val call = inOrder(char('('), space, commaList(term, ")"), space, token(")"))
    val path = Parser { input ->
        val head = located(anyWord.map { Var(it) }).parse(input) ?: return@Parser null
        val keys = zeroOrMore(packageKey).parse(head.nextInput) ?: return@Parser null
        // As in OPA, a `.` or a `[` after the path starts a key, and the package fails if the key fails.
        if (src.getOrNull(keys.nextInput.offset)?.let { it in ".[" } == true) return@Parser null
        // As in OPA, the path is a term, and a `(` after it starts a call. A call is not a path: the error is at the token after it.
        if (src.startsWith("(", keys.nextInput.offset)) {
            val at = space.parse((call.parse(keys.nextInput) ?: return@Parser null).nextInput)!!.nextInput.offset
            throw error(at, "unexpected ${tokenAt(at)}")
        }
        // As in OPA, each key in brackets must be a string. OPA examines the keys after it reads the whole path.
        keys.payload.firstOrNull { !(it is Scalar && it.value is Str) }
            ?.let { throw error(offset(it.location!!), "unexpected ${it.typeName} token: expecting string") }
        Output(Ref(head.payload, keys.payload, location(input.offset, keys.nextInput.offset)), keys.nextInput)
    }
    endedBeforeMinus(inOrder(keyword("package"), space, path).map { (_, _, ref) -> ref })
}

/**
 * [parser], with OPA's error if a `-` comes after its output, also on a later line. OPA does not read a `-` after the
 * path of a package or an import as a part of the next statement. Its parse stops there.
 */
internal fun <T> Grammar.endedBeforeMinus(parser: Parser<T>): Parser<T> = Parser { input ->
    parser.parse(input)?.also { out ->
        val at = space.parse(out.nextInput)!!.nextInput.offset
        if (src.startsWith("-", at)) throw error(at, "unexpected minus token")
    }
}

/** `.name` or `[term]`. As in OPA, the term in brackets can have operators, and [packageDecl] requires a string. */
private val Grammar.packageKey: Parser<Term> by parser {
    oneOf(
        inOrder(char('.'), located(dotKey.map { Scalar(Str(it)) })).map { (_, key) -> key },
        inOrder(char('['), space, infixTerm, space, keyEnd).map { (_, _, t, _, _) -> t },
    )
}

/**
 * An [Import], a default [Rule] as a [RuleStatement], the rules of [definedRules], or a [Misplaced] statement. As in OPA, a keyword cannot be
 * the name of a rule.
 */
private val Grammar.statement: Parser<List<Any>> by parser {
    val declaration = oneOf(importDecl.map { listOf(it) }, defaultRule.map { listOf(RuleStatement(it, emptyList())) }, definedRules, misplacedPackage.map { listOf(it) })
    Parser { input ->
        statementStarts += input.offset
        checkKeywordRuleName(input.offset, default = false)
        val (out, reached) = failuresOf { declaration.parse(input) }
        // As in OPA, a body is a statement only if the declarations failed before the token after it, and so had no error.
        out ?: bodyStatement.parse(input)?.takeIf { (reached ?: input.offset) <= space.parse(it.nextInput)!!.nextInput.offset }
            ?.let { Output(listOf(it.payload), it.nextInput) }
    }
}

/** The [Annotation] of [block], with the [defaultScope] if the block has no `scope`. */
private fun annotation(block: Annotations.Block, defaultScope: String) = Annotation(Annotations.withScope(block.annotations, defaultScope), block.location)

private fun withAnnotations(r: Rule, a: List<Annotation>): Rule = when (r) {
    is Rule.Default -> r.copy(annotations = a)
    is Rule.Defined -> r.copy(annotations = a)
}
