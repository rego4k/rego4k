package rego4k.parser.grammar

import rego4k.builtins.Builtins
import rego4k.builtins.PureBuiltinContext
import java.time.InstantSource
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
 * Whitespace: as in OPA, an expression continues on the next line if the next line can continue it, for example
 * with an operator, `:=`, `in`, `contains` or `or`. If not, a newline separates two body expressions.
 * A ref suffix (`.a`, `[0]`, `(x)`) must come directly after its term.
 */
object RegoParser {
    val KEYWORDS = setOf(
        "as", "default", "else", "false", "import", "package", "not", "null", "true", "with", "some", "in",
        "every", "contains", "if",
    )

    /**
     * Parses a module. The parser reads the YAML of `# METADATA` blocks with the `yaml.unmarshal` builtin of [builtins].
     * If [builtins] has no `yaml.unmarshal` (see `rego4k-builtins-yaml`), a module with a `# METADATA` block is a parse error.
     * The builtin gets the timestamp of the parse from [timestamps].
     */
    fun parseModule(source: String, file: String = "module.rego", builtins: Builtins = Builtins.NONE, timestamps: InstantSource = InstantSource.system()): Module =
        Grammar(file, source).parseModule(PureBuiltinContext(builtins, timestamps.instant()))

    /**
     * Parses a module, but not its `# METADATA` blocks: they stay comments, as in OPA's `ast.ParseModule`.
     * Thus a block with an error is not a parse error. `rego.parse_module` and `Rego` with `MetadataBlocks.COMMENTS` use this function.
     */
    fun parseModuleWithoutAnnotations(source: String, file: String): Module = Grammar(file, source).parseModule(null)

    /** Parses a query. As in OPA, a query has no file name, so its errors give the row and the column: `1:5: ...`. */
    fun parseQuery(source: String): Body = Grammar("", source).run { parseAll(body) }
}
