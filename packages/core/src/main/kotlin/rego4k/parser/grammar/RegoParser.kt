package rego4k.parser.grammar

import rego4k.builtins.Builtins
import rego4k.ast.Body
import rego4k.ast.Module
import rego4k.parser.body
import rego4k.parser.parseModule

/**
 * The parser for Rego (v1 syntax). It uses parser4k combinators.
 *
 * The grammar is in this package and in its `terms` and `exprkinds` packages. These packages have the same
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

    /**
     * Parses a module. The parser reads the YAML of `# METADATA` blocks with the `yaml.unmarshal` builtin of [builtins].
     * If [builtins] has no `yaml.unmarshal` (see `rego4k-builtins-yaml`), a module with a `# METADATA` block is a parse error.
     */
    fun parseModule(source: String, file: String = "module.rego", builtins: Builtins = Builtins.NONE): Module =
        Grammar(file, source).parseModule(builtins)

    fun parseQuery(source: String): Body = Grammar("query", source).run { parseAll(body) }
}
