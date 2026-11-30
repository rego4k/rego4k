package rego4k.parser

import parser4k.Output
import parser4k.Parser
import parser4k.inOrder
import rego4k.ast.Import
import rego4k.ast.sources.Location
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Var
import rego4k.ast.terms.typeName
import rego4k.errors.RegoException
import rego4k.parser.terms.refTerm
import rego4k.ast.sources.Span
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.RegoParser
import rego4k.parser.grammar.identifier
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.values.Str

/**
 * `import data.x`, or `import data.x as y`. Some imports enable `and`, `or` and `not { }` for the rest of the module
 * (see [Grammar.logicOps] and [Grammar.notBodies]). The import must be valid, as OPA's `parseImport` checks it.
 */
internal val Grammar.importDecl: Parser<Import> by parser {
    Parser { input ->
        val start = inOrder(keyword("import"), space).parse(input) ?: return@Parser null
        val path = refTerm.parse(start.nextInput) ?: return@Parser null
        val aliasStart = inOrder(space, keyword("as"), space).parse(path.nextInput)?.nextInput
        val alias = aliasStart?.let { identifier.parse(it) }
        val end = alias?.nextInput ?: path.nextInput
        val decl = Import(path.payload, alias?.payload, Span(input.offset, end.offset))
        checkImport(decl, location(start.nextInput.offset), alias?.let { location(aliasStart.offset) })
        if (decl.dottedPath in LOGIC_IMPORTS) logicOps = true
        if (decl.enablesNotBodies) notBodies = true
        Output(decl, end)
    }
}

private val LOGIC_IMPORTS = setOf("future.keywords", "future.keywords.and", "future.keywords.or", "future.keywords.not", "rego.v2")

/** The keywords that `import future.keywords.x` can import, as OPA lists them. */
private val FUTURE_KEYWORDS = listOf("and", "contains", "every", "if", "in", "not", "or")

/**
 * Throws OPA's compile error if two of the [imports] of a module have the same name: `import data.a` and `import data.b as a`.
 * OPA examines this when it parses a module.
 */
internal fun Grammar.checkImportNames(imports: List<Import>) {
    val seen = HashMap<String, Import>()
    for (imp in imports) {
        val name = imp.alias ?: ((imp.path.path.lastOrNull() as? Scalar)?.value as? Str)?.value ?: (imp.path.head as Var).name
        val earlier = seen.putIfAbsent(name, imp) ?: continue
        val text = src.substring(earlier.span!!.start, earlier.span.end).split(Regex("\\s+")).joinToString(" ")
        throw RegoException(RegoException.COMPILE, "import must not shadow $text", location(imp.span!!.start))
    }
}

/** Throws OPA's parse error if [decl] is not a valid import. [at] is the location of the path, [aliasAt] of the alias. */
private fun checkImport(decl: Import, at: Location, aliasAt: Location?) {
    fun error(message: String, location: Location = at): Nothing = throw RegoException.parse(location, message)
    val root = (decl.path.head as Var).name
    if (root !in setOf("data", "input", "future", "rego"))
        error("unexpected import path, must begin with one of: {data, future, input, rego}, got: $root (hint: if this is unexpected, try updating OPA)")
    decl.path.path.firstOrNull { !(it is Scalar && it.value is Str) }?.let { error("unexpected ${it.typeName} token: expecting string") }
    val keys = decl.path.path.map { ((it as Scalar).value as Str).value }
    when (root) {
        "future" -> {
            if (keys.firstOrNull() != "keywords") error("invalid import, must be `future.keywords`")
            if (aliasAt != null) error("`future` imports cannot be aliased", aliasAt)
            if (keys.size == 2 && keys[1] !in FUTURE_KEYWORDS) error("unexpected keyword, must be one of [${FUTURE_KEYWORDS.joinToString(" ")}]")
        }
        "rego" -> {
            if (keys != listOf("v1") && keys != listOf("v2")) error("invalid import `${decl.dottedPath}`, must be one of: `rego.v1`, `rego.v2`")
            if (aliasAt != null) error("`rego` imports cannot be aliased", aliasAt)
        }
        else -> {
            if (decl.alias == "input" || decl.alias == "data")
                error("unexpected import alias, must not be a reserved name, got: ${decl.alias}", aliasAt!!)
            val last = keys.lastOrNull() ?: root
            if (decl.alias == null && last in RegoParser.KEYWORDS)
                error("unexpected import path, must not end with a keyword, got: $last (hint: import a different path or use an alias)")
        }
    }
}
