package rego4k.parse

import rego4k.ast.Body
import rego4k.ast.Module
import rego4k.ast.term.Term
import rego4k.parse.term.term

/**
 * The parser for Rego (v1 syntax). It uses parser4k combinators.
 *
 * The grammar is in this package and in its `term` and `exprkind` packages. These packages have the same
 * structure as the AST packages: the parser for an AST class is in the file with the same name.
 * The parsers are extension properties on [Grammar], which holds the state of one parse.
 *
 * Whitespace: a newline separates body expressions. Thus an infix operator or a ref suffix
 * must be on the same line as its left operand. Inside brackets and after operators,
 * newlines have no effect.
 */
object RegoParser {
    val KEYWORDS = setOf(
        "as", "default", "else", "false", "import", "package", "not", "null", "true", "with", "some", "in",
        "every", "contains", "if",
    )

    fun parseModule(source: String, file: String = "module.rego"): Module = Grammar(file, source).parseModule()

    fun parseQuery(source: String): Body = Grammar("query", source).run { parseAll(body) }

    fun parseTerm(source: String): Term = Grammar("term", source).run { parseAll(term) }
}
