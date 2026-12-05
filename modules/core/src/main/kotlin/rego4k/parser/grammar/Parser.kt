package rego4k.parser.grammar

import rego4k.builtins.Builtin
import rego4k.builtins.Builtins
import rego4k.builtins.contexts.PureBuiltinContext
import rego4k.ast.Body
import rego4k.ast.Module
import rego4k.parser.body
import rego4k.parser.parseModule

/**
 * The parser of Rego (v1 syntax). It gives the AST of a module or of a query. `Rego` gets it as a part, so that a user
 * can replace it or decorate it. `Parser()` gives the parser of this package (see [RegoParser]).
 */
interface Parser {
    /** Parses the module [source] of the file [file]. The [file] is in each location of the module, and in its errors. */
    fun parseModule(source: String, file: String): Module

    /** Parses a query. As in OPA, a query has no file name, so its errors give the row and the column: `1:5: ...`. */
    fun parseQuery(source: String): Body

    companion object {
        /** The parser of this package. See [RegoParser] for the [builtins] and the [metadataBlocks]. */
        @JvmStatic
        @JvmOverloads
        @JvmName("create")
        operator fun invoke(builtins: Builtins = Builtins.NONE, metadataBlocks: MetadataBlocks = MetadataBlocks.ANNOTATIONS): Parser =
            RegoParser(builtins, metadataBlocks)
    }
}

/** The keywords of Rego. A keyword is not a name: for example, a rule cannot have the name `contains`. */
val KEYWORDS = setOf(
    "as", "default", "else", "false", "import", "package", "not", "null", "true", "with", "some", "in",
    "every", "contains", "if",
)

/**
 * What the parser does with a `# METADATA` block. A block is a comment `# METADATA` in column 1, and the
 * YAML in the comments below it. It holds the annotations of the next rule or `package` declaration.
 *
 * ```
 * Rego(Builtins.Pure.stdlib(Re2Engine) + Builtins.yaml)                                              // ANNOTATIONS: the default
 * Rego(Builtins.Pure.stdlib(Re2Engine), parser = Parser(metadataBlocks = MetadataBlocks.COMMENTS))  // no YAML: the blocks stay comments
 * ```
 */
enum class MetadataBlocks {
    /**
     * The parser reads each block as annotations, as OPA does. It reads the YAML with the `yaml.unmarshal` builtin of the
     * parser (`rego4k-builtins-yaml`). If the parser does not have it, a block is a parse error.
     * A block with an error is a parse error, for example YAML that is not valid or a `scope` that does not fit its statement.
     */
    ANNOTATIONS,

    /**
     * The blocks stay comments, as with `ProcessAnnotation: false` in OPA's parser. Then the parser needs no YAML builtin.
     * A rule and a package have no annotations, so the results change for a policy that reads its annotations:
     * - `rego.metadata.rule()` gives `{}`.
     * - `rego.metadata.chain()` gives one entry, with the `path` of the rule and no `annotations`.
     * - A block with an error is not a parse error, and two blocks for the same package are not a type error.
     *
     * Use this option only if the policies do not read their annotations.
     */
    COMMENTS,
}

/**
 * The parser of Rego with the grammar of this package. It uses parser4k combinators.
 *
 * The grammar is in this package and in its `terms` and `exprkinds` packages. These packages have the same
 * structure as the AST packages: the parser for an AST class is in the file with the same name.
 * The parsers are extension properties on [Grammar], which holds the state of one parse.
 *
 * Whitespace: as in OPA, an expression continues on the next line if the next line can continue it, for example
 * with an operator, `:=`, `in`, `contains` or `or`. If not, a newline separates two body expressions.
 * A ref suffix (`.a`, `[0]`, `(x)`) must come directly after its term.
 *
 * With [MetadataBlocks.ANNOTATIONS], the parser reads the YAML of a `# METADATA` block with the `yaml.unmarshal` builtin of
 * [builtins]. If [builtins] has no `yaml.unmarshal` (see `rego4k-builtins-yaml`), a module with a `# METADATA` block is a
 * parse error. With [MetadataBlocks.COMMENTS], a block stays a comment, as in OPA's `ast.ParseModule`.
 *
 * Two parsers are equal if they give the same AST for each module: they have the same [metadataBlocks], and the same
 * [calledBuiltins]. The key of a cached policy compares them.
 */
class RegoParser(private val builtins: Builtins, private val metadataBlocks: MetadataBlocks) : Parser {
    /**
     * The builtins that the parser calls: `yaml.unmarshal` for a `# METADATA` block, and each builtin that it calls (see
     * [Builtin.calls]). With [MetadataBlocks.COMMENTS], the parser calls no builtin. A [Builtin] is equal only to itself.
     */
    val calledBuiltins: Set<Builtin> by lazy {
        val called = mutableSetOf<Builtin>()
        if (metadataBlocks == MetadataBlocks.ANNOTATIONS) {
            val pending = ArrayDeque(listOf("yaml.unmarshal"))
            while (pending.isNotEmpty()) {
                val builtin = builtins[pending.removeFirst()] ?: continue
                if (called.add(builtin)) pending += builtin.calls
            }
        }
        called
    }

    override fun parseModule(source: String, file: String): Module = when (metadataBlocks) {
        MetadataBlocks.ANNOTATIONS -> Grammar(file, source).parseModule(PureBuiltinContext(builtins))
        MetadataBlocks.COMMENTS -> Grammar(file, source).parseModule(null)
    }

    override fun parseQuery(source: String): Body = Grammar("", source).run { parseAll(body) }

    override fun equals(other: Any?) = this === other || other is RegoParser && metadataBlocks == other.metadataBlocks && calledBuiltins == other.calledBuiltins

    override fun hashCode() = metadataBlocks.hashCode() * 31 + calledBuiltins.hashCode()
}
