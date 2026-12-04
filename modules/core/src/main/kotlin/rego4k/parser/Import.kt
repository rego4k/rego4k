package rego4k.parser

import parser4k.Output
import parser4k.Parser
import parser4k.inOrder
import rego4k.ast.Import
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Var
import rego4k.ast.terms.typeName
import rego4k.parser.terms.refTerm
import rego4k.ast.sources.Span
import rego4k.parser.grammar.Grammar
import rego4k.parser.grammar.KEYWORDS
import rego4k.parser.grammar.anyWord
import rego4k.parser.grammar.identifier
import rego4k.parser.grammar.keyword
import rego4k.parser.grammar.parser
import rego4k.parser.grammar.space
import rego4k.parser.grammar.tokenAt
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/**
 * `import data.x`, or `import data.x as y`. Some imports enable `and`, `or` and `not { }` for the rest of the module
 * (see [Grammar.logicOps] and [Grammar.notBodies]). The import must be valid, as OPA's `parseImport` checks it.
 * As in OPA, a `-` cannot come after the import ([endedBeforeMinus]).
 */
@Rego4kVolatile val Grammar.importDecl: Parser<Import> by parser {
    endedBeforeMinus(Parser { input ->
        val start = inOrder(keyword("import"), space).parse(input) ?: return@Parser null
        // As in OPA, a word must start the path. If the path fails, OPA's error "expected path" comes after its error.
        anyWord.parse(start.nextInput) ?: return@Parser null
        val path = refTerm.parse(start.nextInput) ?: return@Parser null.also { noteError(furthest, "expected path") }
        val aliasStart = inOrder(space, keyword("as"), space).parse(path.nextInput)?.nextInput
        // As in OPA, a var must come after `as`: `import data.x as contains` is "unexpected contains keyword: expected var".
        val alias = aliasStart?.let { at ->
            identifier.parse(at)?.takeIf { it.payload != "contains" } ?: throw error(at.offset, "unexpected ${tokenAt(at.offset)}: expected var")
        }
        val end = alias?.nextInput ?: path.nextInput
        val aliasLocation = alias?.let { location(aliasStart.offset, it.nextInput.offset) }
        val decl = Import(path.payload, alias?.payload, Span(input.offset, end.offset), location(input.offset, input.offset + "import".length), aliasLocation)
        checkImport(decl, start.nextInput.offset, alias?.let { aliasStart.offset })
        if (decl.dottedPath in LOGIC_IMPORTS) logicOps = true
        if (decl.enablesNotBodies) notBodies = true
        Output(decl, end)
    })
}

private val LOGIC_IMPORTS = setOf("future.keywords", "future.keywords.and", "future.keywords.or", "future.keywords.not", "rego.v2")

/** The keywords that `import future.keywords.x` can import, as OPA lists them. */
@Rego4kVolatile val FUTURE_KEYWORDS = listOf("and", "contains", "every", "if", "in", "not", "or")

/**
 * Throws OPA's parse error if [decl] is not a valid import. [at] is the offset of the path, [aliasAt] of the alias.
 * As in OPA, an error of one key of the path is at the key.
 */
private fun Grammar.checkImport(decl: Import, at: Int, aliasAt: Int?) {
    fun reject(message: String, offset: Int = at): Nothing = throw error(offset, message)
    val root = (decl.path.head as Var).name
    if (root !in setOf("data", "input", "future", "rego"))
        reject("unexpected import path, must begin with one of: {data, future, input, rego}, got: $root (hint: if this is unexpected, try updating OPA)")
    decl.path.path.firstOrNull { !(it is Scalar && it.value is Str) }?.let { reject("unexpected ${it.typeName} token: expecting string", offset(it.location!!)) }
    val keys = decl.path.path.map { ((it as Scalar).value as Str).value }
    when (root) {
        "future" -> {
            if (keys.firstOrNull() != "keywords") reject("invalid import, must be `future.keywords`")
            if (aliasAt != null) reject("`future` imports cannot be aliased", aliasAt)
            if (keys.size == 2 && keys[1] !in FUTURE_KEYWORDS) reject("unexpected keyword, must be one of [${FUTURE_KEYWORDS.joinToString(" ")}]")
        }
        "rego" -> {
            if (keys != listOf("v1") && keys != listOf("v2")) reject("invalid import `${decl.dottedPath}`, must be one of: `rego.v1`, `rego.v2`")
            if (aliasAt != null) reject("`rego` imports cannot be aliased", aliasAt)
        }
        else -> {
            if (decl.alias == "input" || decl.alias == "data")
                reject("unexpected import alias, must not be a reserved name, got: ${decl.alias}", aliasAt!!)
            val last = keys.lastOrNull() ?: root
            if (decl.alias == null && last in KEYWORDS)
                reject("unexpected import path, must not end with a keyword, got: $last (hint: import a different path or use an alias)", offset((decl.path.path.lastOrNull() ?: decl.path.head).location!!))
        }
    }
}
