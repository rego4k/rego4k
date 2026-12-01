package rego4k.parser

import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.terms.typeName
import rego4k.errors.RegoException
import rego4k.values.Str
import parser4k.Input
import parser4k.Parser
import parser4k.char
import parser4k.inOrder
import parser4k.map
import parser4k.oneOf
import parser4k.zeroOrMore
import rego4k.builtins.Builtins
import rego4k.ast.Import
import rego4k.ast.annotations.Annotation
import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.parser.terms.term
import rego4k.ast.sources.Location
import rego4k.ast.sources.Span
import rego4k.parser.grammar.Annotations
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.anyWord
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.parser.grammar.token

/**
 * Parses the source text as a module: `package`, then imports and rules. If [builtins] is not null, the `# METADATA` blocks
 * become annotations (see [rego4k.parser.grammar.RegoParser.parseModule]). If it is null, the blocks stay comments.
 */
internal fun Grammar.parseModule(builtins: Builtins?): Module {
    val start = space.parse(Input(src, if (src.startsWith('\uFEFF')) 1 else 0))!!.nextInput
    if (keyword("package").parse(start) == null) missingPackage(start.offset)
    var packageSpan: Span? = null
    val pkg = Parser { input ->
        packageDecl.parse(input)?.also { packageSpan = Span(input.offset, it.nextInput.offset) }
    }
    val (ref, statements) = parseAll(inOrder(pkg, zeroOrMore(inOrder(space, statement).map { (_, s) -> s }))).let { (ref, s) -> ref to s.flatten() }
    // A rule of a more body has no span and no annotations. The block above the statement belongs to the first rule.
    val annotations: Map<Any, List<Annotations.Block>> = builtins?.let { annotations(listOf(packageSpan!!) + statements.filter { it !is Rule || it.span != null }, it) } ?: emptyMap()
    return Module(
        pkg = ref,
        imports = statements.filterIsInstance<Import>(),
        rules = statements.filterIsInstance<Rule>().map { r -> annotations[r]?.let { withAnnotations(r, it.map { b -> annotation(b, "rule") }) } ?: r },
        annotations = annotations[packageSpan!!].orEmpty().map { annotation(it, "package") },
        packageSpan = packageSpan,
        comments = commentList(),
    )
}

/**
 * Throws OPA's error for a module that does not start with `package`. The first statement starts at [first].
 * As in OPA, a module without statements is empty. If the statements have a parse error, that error comes first.
 * If not, the error is "package expected". As in OPA, a statement can be a body here, for example `q`.
 */
private fun Grammar.missingPackage(first: Int): Nothing {
    if (first >= src.length) throw RegoException.parse(Location(file, 0, 0), "empty module")
    parseAll(zeroOrMore(inOrder(space, oneOf(statement, body.map { listOf(it) }))))
    throw RegoException.parse(location(first), "package expected")
}

/**
 * The `# METADATA` blocks of each statement: the package [Span], an [Import] or a [Rule].
 * As in OPA, a block belongs to the first statement below its first row. A statement can have more than one block.
 * As each parse error, an error in the YAML of a block has the line of the source and a `^` below the error.
 * As in OPA, an error of the scope of a block does not have them.
 */
private fun Grammar.annotations(statements: List<Any>, builtins: Builtins): Map<Any, List<Annotations.Block>> {
    val rows = statements.map { location(it.start()).row }
    val out = HashMap<Any, MutableList<Annotations.Block>>()
    val blocks = try {
        Annotations.blocks(commentList(), builtins)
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

/** `package a.b.c` or `package a["b"].c`. As in OPA, each part of the path can be a keyword: `package if`. */
private val Grammar.packageDecl: Parser<Ref> by parser {
    inOrder(keyword("package"), space, anyWord, zeroOrMore(packageKey)).map { (_, _, head, keys) -> Ref(Var(head), keys) }
}

/** `.name` or `[term]`. As in OPA, a term in brackets that is not a string is a parse error. */
private val Grammar.packageKey: Parser<Term> by parser {
    val key = Parser { input ->
        term.parse(input)?.also {
            val t = it.payload
            if (!(t is Scalar && t.value is Str)) throw error(input.offset, "unexpected ${t.typeName} token: expecting string")
        }
    }
    oneOf(
        inOrder(char('.'), anyWord).map { (_, name) -> Scalar(Str(name)) },
        inOrder(char('['), space, key, space, token("]")).map { (_, _, t, _, _) -> t },
    )
}

/** An [Import], a default [Rule], or the rules of [definedRules]. As in OPA, a keyword cannot be the name of a rule. */
private val Grammar.statement: Parser<List<Any>> by parser {
    val statement = oneOf(importDecl.map { listOf(it) }, defaultRule.map { listOf(it) }, definedRules)
    Parser { input ->
        statementStarts += input.offset
        checkKeywordRuleName(input.offset, default = false)
        statement.parse(input)
    }
}

/** The [Annotation] of [block], with the [defaultScope] if the block has no `scope`. */
private fun annotation(block: Annotations.Block, defaultScope: String) = Annotation(Annotations.withScope(block.annotations, defaultScope), block.location)

private fun withAnnotations(r: Rule, a: List<Annotation>): Rule = when (r) {
    is Rule.Default -> r.copy(annotations = a)
    is Rule.Defined -> r.copy(annotations = a)
}
