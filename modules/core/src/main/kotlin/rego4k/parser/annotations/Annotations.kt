package rego4k.parser.annotations

import rego4k.builtins.*
import rego4k.builtins.contexts.PureBuiltinContext
import rego4k.errors.RegoException
import rego4k.values.*
import rego4k.ast.sources.Comment
import rego4k.ast.sources.Location
import rego4k.optins.Rego4kVolatile

/**
 * `# METADATA` comment blocks, as OPA finds them. A block starts with a comment `# METADATA` in column 1.
 * The comments in column 1 on the next rows are the YAML of the block, up to the next `# METADATA` comment.
 * The block holds the annotations of the first statement (package, import or rule) below its first row.
 */
@Rego4kVolatile object Annotations {
    /** True if the comment starts a `# METADATA` block: it is in column 1, and its text starts with `METADATA`. */
    val Comment.isMetadata: Boolean get() = location.col == 1 && text.trim().startsWith("METADATA")

    /**
     * The text of a block, as OPA makes it for the location of the block: `# METADATA`, then `# ` and the text of each
     * comment of the YAML without its first space, with a newline between the lines.
     */
    private fun text(block: List<Comment>) = "# METADATA\n" + block.drop(1).joinToString("\n") { "# " + it.text.removePrefix(" ") }

    /**
     * A `# METADATA` block: the [location] of its first comment, with the [text] of the block, and the parsed YAML of
     * the block.
     */
    class Block(val location: Location, val annotations: Obj)

    /**
     * The blocks in [comments]. The `yaml.unmarshal` builtin of the [context] reads the YAML.
     * If there is no such builtin, a block is a parse error.
     */
    fun blocks(comments: List<Comment>, context: PureBuiltinContext): List<Block> {
        val blocks = mutableListOf<Block>()
        var i = 0
        while (i < comments.size) {
            if (!comments[i].isMetadata) {
                i++
                continue
            }
            val block = mutableListOf(comments[i])
            i++
            while (i < comments.size && comments[i].continues(comments[i - 1])) block += comments[i++]
            blocks += Block(block[0].location.copy(text = text(block)), parse(block, context))
        }
        return blocks
    }

    private fun Comment.continues(previous: Comment) = location.col == 1 && location.row == previous.location.row + 1 && !isMetadata

    /**
     * The annotations of the [block]: the comment `# METADATA`, then the comments with the YAML.
     * The errors of the fields are at the `# METADATA` comment. For a YAML error, see [yamlErrorLocation].
     */
    private fun parse(block: List<Comment>, context: PureBuiltinContext): Obj {
        val location = block[0].location
        val yaml = block.drop(1).joinToString("") { it.text.removePrefix(" ") + "\n" }
        if (yaml.isBlank()) throw RegoException.parse(location, "expected METADATA block, found whitespace")
        if ("yaml.unmarshal" !in context.builtins) throw RegoException.parse(location, "METADATA needs the yaml.unmarshal builtin (rego4k-builtins-yaml), or MetadataBlocks.COMMENTS")
        val parsed = try {
            context.call("yaml.unmarshal", Str(yaml))
        } catch (e: BuiltinException) {
            yamlError(e.message ?: "yaml: invalid", block.drop(1))
        }
        val annotations = when (parsed) {
            is Obj -> parsed
            null, is Null -> Obj.EMPTY
            else -> yamlError("yaml: unmarshal errors:\n  line 1: cannot unmarshal ${yamlNode(parsed)} into ast.rawAnnotation", block.drop(1))
        }
        return try {
            AnnotationFields.read(annotations)
        } catch (e: AnnotationFields.FieldException) {
            throw RegoException.parse(location, e.message!!)
        }
    }

    /**
     * Throws OPA's parse error for the YAML error [message] in the [yaml] comments of a block. As in OPA, the message gets a hint
     * for each comment where a character that is not a space comes after a `:`.
     */
    private fun yamlError(message: String, yaml: List<Comment>): Nothing {
        val hints = yaml.mapNotNull { comment ->
            val parts = comment.text.split(':').drop(1)
            val symbols = parts.withIndex()
                .takeWhile { (i, part) -> !(part.isEmpty() && i == parts.size - 1) && !part.startsWith(' ') && !part.startsWith('\t') }
                .map { (_, part) -> goQuotedRune(part.codePoints().findFirst().orElse(0xFFFD)) }
            symbols.takeIf { it.isNotEmpty() }?.let {
                "\n  Hint: on line ${comment.location.row}, symbol(s) ${it.joinToString(" ", "[", "]")} immediately following" +
                    " a key/value separator ':' is not a legal yaml space character"
            }
        }
        throw RegoException.parse(yamlErrorLocation(message, yaml), message + hints.joinToString(""))
    }

    /** The code point [c] as Go's `%+q` writes a rune: `'<'`, or with an escape if it is not printable ASCII, for example `'\u00e9'`. */
    private fun goQuotedRune(c: Int): String = when {
        c == '\''.code || c == '\\'.code -> "'\\${c.toChar()}'"
        c in 0x20..0x7E -> "'${c.toChar()}'"
        c <= 0xFFFF -> "'\\u%04x'".format(c)
        else -> "'\\U%08x'".format(c)
    }

    /**
     * The location of the YAML error [message] in the [yaml] comments of a block, as OPA finds it. OPA uses the line number N
     * of the message as an index (from 0) in the comments. Thus the error is at comment N + 1, or at the last comment.
     * If the message has no line number, the error is at the first comment.
     */
    private fun yamlErrorLocation(message: String, yaml: List<Comment>): Location {
        val line = Regex("^yaml:(?: unmarshal errors:\\s*)? line (\\d+):").find(message)?.groupValues?.get(1)?.toInt() ?: 0
        return yaml[minOf(line, yaml.size - 1)].location
    }

    /** The tag of a YAML node with the value [v], and the start of its text, as Go's YAML decoder writes them in an error. */
    private fun yamlNode(v: Value): String {
        val (tag, text) = when (v) {
            is Arr -> return "!!seq"
            is Str -> "!!str" to v.value
            is Bool -> "!!bool" to v.value.toString()
            is Num -> (if (v.text.any { it in ".eE" }) "!!float" else "!!int") to v.text
            else -> return "!!map"
        }
        return "$tag `${if (text.length > 10) text.take(7) + "..." else text}`"
    }

    /**
     * Throws a parse error if the scope of the [block] does not fit the [statement] below it, as OPA does.
     * [statement] is `package`, `import` or `rule`, or null if no statement is below the block.
     */
    fun checkScope(block: Block, statement: String?) {
        val scope = (block.annotations["scope"] as? Str)?.value ?: statement ?: ""
        val want = when (scope) {
            "rule", "document" -> "rule"
            "package", "subpackages" -> "package"
            else -> throw RegoException.parse(
                block.location, "invalid annotation scope '$scope'. Use one of 'rule', 'document', 'package', or 'subpackages'",
            )
        }
        if (statement != want) {
            throw RegoException.parse(block.location, "annotation scope '$scope' must be applied to $want${statement?.let { " (have $it)" } ?: ""}")
        }
    }

    /** The annotations [a] with the [defaultScope] if they have no scope. OPA always reports a scope. */
    fun withScope(a: Obj, defaultScope: String): Obj = if (a["scope"] == null) a.with(Str("scope"), Str(defaultScope)) else a
}
