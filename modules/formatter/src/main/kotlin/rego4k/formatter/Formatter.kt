package rego4k.formatter

import rego4k.parser.grammar.Parser
import rego4k.parser.grammar.MetadataBlocks
import rego4k.ast.Expr
import rego4k.ast.Import
import rego4k.ast.Module
import rego4k.ast.Rule
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.sources.Comment
import rego4k.ast.terms.ArrayCompr
import rego4k.ast.terms.ObjectCompr
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.SetCompr
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.errors.RegoException
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/**
 * The formatter of Rego v1 modules. It gives the text of `opa fmt` of OPA 1.23.0, byte for byte: it is a port of OPA's
 * `format.go`. Like OPA's formatter, it keeps the line breaks of the source in the collections, the calls and the bodies,
 * and it keeps the comments.
 */
object Formatter {
    /**
     * The formatted text of the module [source]. The parser reads the `# METADATA` blocks as comments, as `opa fmt` does.
     * A source that does not parse gives the [rego4k.errors.RegoException] of the parser.
     *
     * As `opa fmt` does, the formatter parses its result. If the result does not parse, or if the formatter cannot write
     * the module, it throws a [FormatException]. For example, OPA writes `default p.q()` as `default p.q()`, which does
     * not parse.
     */
    @JvmStatic
    @JvmOverloads
    fun format(source: String, file: String = "policy.rego"): String {
        val result = layout(Parser(metadataBlocks = MetadataBlocks.COMMENTS).parseModule(source, file), source)
        try {
            Parser(metadataBlocks = MetadataBlocks.COMMENTS).parseModule(result, file)
        } catch (e: RegoException) {
            throw FormatException("$file was formatted, but the result does not parse: ${e.message}")
        }
        return result
    }
}

/** The text of [module], which the parser read from [source]. */
@Rego4kVolatile fun layout(module: Module, source: String): String {
    val src = Source(source)
    val layout = Layout(src, moduleOptions(module))
    // OPA's comment has no carriage returns and no whitespace at its end. The text of its location is the source text.
    val comments = module.comments.map { Comment(it.location.copy(text = "#" + it.text), it.text.trimEnd()) }
    layout.writeModule(module, formatImports(module.imports, src, extraFutureKeywords(module)), ruleViews(module, src), comments)
    return layout.text()
}

/** The formatter cannot format a module that parses. The message tells why. */
class FormatException(message: String) : RuntimeException(message)

/**
 * The options of OPA's formatter for one module:
 * - [refHeads]: if one rule needs a ref head, for example `a.b.c := 1` or `a.b contains 1`, the formatter writes each
 *   head as a ref. Else it writes `p.q` as `p["q"]`.
 * - [notBodies]: the module has `not` bodies (see `Import.enablesNotBodies`).
 * - [keywords]: the keywords of the module. A key with the name of a keyword keeps its brackets.
 */
@Rego4kVolatile class ModuleOptions(val refHeads: Boolean, val notBodies: Boolean, val keywords: Set<String>)

/** The keywords of Rego v1. `rego.v2` adds `and` and `or`, and an import of `future.keywords` adds its keyword. */
@Rego4kVolatile val KEYWORDS_V1: Set<String> = setOf("not", "package", "import", "as", "default", "else", "with", "null", "true", "false", "some", "if", "contains", "in", "every")

/**
 * The options of OPA's formatter for [module]: whether a rule needs a ref head, whether the module has `not` bodies, and
 * the keywords of the module.
 */
@Rego4kVolatile fun moduleOptions(module: Module): ModuleOptions {
    val rules = module.rules.flatMap { generateSequence(it) { r -> (r as? Rule.Defined)?.elseRule } }
    val refHeads = rules.any { r ->
        val headLen = 1 + r.head.ref.path.size
        headLen > 2 || headLen == 2 && r.head.key != null
    }
    val paths = module.imports.map { it.dottedPath }
    val futureKeywords = module.imports.filter { it.alias == null && it.path.path.size == 2 && it.dottedPath.startsWith("future.keywords.") }
        .map { ((it.path.path[1] as Scalar).value as Str).value }
    val keywords = if ("rego.v2" in paths) KEYWORDS_V1 + setOf("and", "or") else KEYWORDS_V1 + futureKeywords
    return ModuleOptions(refHeads, module.imports.any { it.enablesNotBodies }, keywords)
}

/**
 * The keywords that the module uses and that need an import in Rego v1: `not` with a body, `and` and `or`. If the module
 * imports `rego.v1`, the formatter removes the imports of `future.keywords`, so it must add these again.
 */
private fun extraFutureKeywords(module: Module): Set<String> {
    val found = HashSet<String>()
    val notBodies = module.imports.any { it.enablesNotBodies }
    fun visit(e: Expr) {
        when (val k = e.kind) {
            is Not -> { if (notBodies) found += "not"; visit(k.expr) }
            is Logic.And -> { found += "and"; visit(k.left); visit(k.right) }
            is Logic.Or -> { found += "or"; visit(k.left); visit(k.right) }
            is Block -> k.body.forEach(::visit)
            is Every -> k.body.forEach(::visit)
            is TermExpr -> visitTerm(k.term, ::visit)
            else -> {}
        }
    }
    module.rules.flatMap { generateSequence(it) { r -> (r as? Rule.Defined)?.elseRule } }.forEach { r ->
        (r as? Rule.Defined)?.body?.forEach(::visit)
    }
    return found
}

/** Visits the bodies of the comprehensions in [t]. */
private fun visitTerm(t: Term, visit: (Expr) -> Unit) {
    when (t) {
        is ArrayCompr -> t.body.forEach(visit)
        is SetCompr -> t.body.forEach(visit)
        is ObjectCompr -> t.body.forEach(visit)
        else -> {}
    }
}

/**
 * The imports as OPA's formatter writes them for Rego v1 (OPA's `formatImports`):
 * - With `import rego.v2`, the formatter removes `import rego.v1`.
 * - With `import rego.v1` or `import rego.v2`, the formatter removes the imports of `future`, because these versions have
 *   the keywords. Then it adds `future.keywords.not`, `and` or `or` again if the module uses them without `rego.v2`.
 */
private fun formatImports(imports: List<Import>, source: Source, extra: Set<String>): List<ModuleImport> {
    var result = imports.map { ModuleImport(it.path, it.alias, source.loc(it.location), added = false) }
    val regoV2 = imports.any { it.dottedPath == "rego.v2" }
    if (regoV2) result = result.filter { it.dotted != "rego.v1" }
    val regoV1 = result.any { it.dotted == "rego.v1" } || regoV2
    if (!regoV1) return result
    result = result.filter { !it.dotted.startsWith("future") }
    if (regoV2) return result
    for (kw in listOf("not", "and", "or").filter { it in extra }) {
        if (result.any { it.dotted == "future.keywords" || it.dotted == "future.keywords.$kw" }) continue
        val maxRow = result.filter { it.dotted.startsWith("future") || it.dotted == "rego.v1" }.maxOfOrNull { it.loc.row } ?: 0
        val path = Ref(Var("future"), listOf(Scalar(Str("keywords")), Scalar(Str(kw))))
        result = result + ModuleImport(path, null, if (maxRow == 0) Loc.DEFAULT else Loc(maxRow + 1, 1, -1, "", isDefault = true), added = true)
    }
    return result
}

private val ModuleImport.dotted: String get() = Import(path, alias).dottedPath

/** The rules of the module in the form of OPA's AST, with their `else` branches. */
private fun ruleViews(module: Module, source: Source): List<RuleView> = module.rules.map { rule ->
    val span = rule.span
    if (span == null) {
        // A rule of a more body: the location of its `{` and the text of the body.
        val start = source.loc(rule.location).offset
        val loc = source.loc(start, bodyEnd(source, rule as Rule.Defined))
        RuleView(rule, loc, loc, isElse = false, chained = true, bodyAtRuleLoc = false, elseView = null)
    } else {
        val loc = source.loc(span.start, span.end)
        val head = rule.head
        val headStart = source.loc(head.ref.location).offset
        RuleView(rule, loc, source.loc(headStart, headEnd(source, rule)), false, false, false, elseView(rule, span.end, source))
    }
}

/** The view of the `else` branch of [rule], or null. The text of a branch ends at the end of the rule ([end]). */
private fun elseView(rule: Rule, end: Int, source: Source): RuleView? {
    val branch = (rule as? Rule.Defined)?.elseRule ?: return null
    val start = source.loc(branch.location).offset
    val value = branch.head.value?.takeIf { it.location != null }
    val headEndOffset = value?.let { source.loc(it.location).let { v -> v.offset + v.text.length } } ?: (start + "else".length)
    var p = skipSpace(source.text, headEndOffset)
    if (source.text.startsWith("if", p)) p = skipSpace(source.text, p + 2)
    val braces = p < source.text.length && source.text[p] == '{'
    return RuleView(
        branch, source.loc(start, end), source.loc(start, headEndOffset), isElse = true, chained = false,
        bodyAtRuleLoc = branch.body.isNotEmpty() && !braces, elseView = elseView(branch, end, source),
    )
}

/** The offset of the end of the head of [rule]: after its value, its key, its args or its ref. */
private fun headEnd(source: Source, rule: Rule): Int {
    val head = rule.head
    fun end(t: Term?): Int = t?.location?.let { l -> source.loc(l).let { it.offset + it.text.length } } ?: -1
    val args = head.args?.let { args -> closeAfter(source.text, maxOf(end(args.lastOrNull()), end(head.ref)), ')') } ?: -1
    return maxOf(end(head.ref), args, end(head.key), end(head.value))
}

/** The offset after the `}` of the body of a rule of a more body. */
private fun bodyEnd(source: Source, rule: Rule.Defined): Int {
    val last = rule.body.last()
    val loc = source.loc(last.location)
    return closeAfter(source.text, loc.offset + loc.text.length, '}')
}

/** The offset after the first [c] at or after [offset], after whitespace, comments, `;` and `,`. */
private fun closeAfter(text: String, offset: Int, c: Char): Int {
    var p = offset
    while (p < text.length && text[p] != c) {
        p = if (text[p] == '#') text.indexOf('\n', p).let { if (it < 0) text.length else it } else p + 1
    }
    return minOf(p + 1, text.length)
}

/** The offset of the first character at or after [offset] that is not whitespace and not in a comment. */
private fun skipSpace(text: String, offset: Int): Int {
    var p = offset
    while (p < text.length) {
        when {
            text[p].isWhitespace() -> p++
            text[p] == '#' -> p = text.indexOf('\n', p).let { if (it < 0) text.length else it }
            else -> return p
        }
    }
    return p
}
