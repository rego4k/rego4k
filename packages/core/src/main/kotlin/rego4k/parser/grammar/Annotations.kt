package rego4k.parser.grammar

import rego4k.builtins.*
import rego4k.errors.RegoException
import rego4k.values.*
import rego4k.ast.sources.Location

/**
 * `# METADATA` comment blocks, as OPA finds them. A block starts with a comment `# METADATA` in column 1.
 * The comments in column 1 on the next rows are the YAML of the block, up to the next `# METADATA` comment.
 * The block holds the annotations of the first statement (package, import or rule) below its first row.
 */
internal object Annotations {
    /** A comment of the source text: its [location] and its [text] after the `#`. */
    class Comment(val location: Location, val text: String) {
        val isMetadata: Boolean get() = location.col == 1 && text.trim().startsWith("METADATA")
    }

    /** A `# METADATA` block: the [location] of its first comment, and the parsed YAML of the block. */
    class Block(val location: Location, val annotations: Obj)

    /**
     * The blocks in [comments]. The `yaml.unmarshal` builtin of [builtins] reads the YAML.
     * If there is no such builtin, a block is a parse error.
     */
    fun blocks(comments: List<Comment>, builtins: Builtins): List<Block> {
        val blocks = mutableListOf<Block>()
        var i = 0
        while (i < comments.size) {
            if (!comments[i].isMetadata) {
                i++
                continue
            }
            val location = comments[i].location
            val yaml = StringBuilder()
            i++
            while (i < comments.size && comments[i].continues(comments[i - 1])) {
                yaml.append(comments[i].text.removePrefix(" ")).append('\n')
                i++
            }
            blocks += Block(location, parse(yaml.toString(), location, builtins))
        }
        return blocks
    }

    private fun Comment.continues(previous: Comment) = location.col == 1 && location.row == previous.location.row + 1 && !isMetadata

    private fun parse(yaml: String, location: Location, builtins: Builtins): Obj {
        if (yaml.isBlank()) throw RegoException.parse(location, "expected METADATA block, found whitespace")
        if ("yaml.unmarshal" !in builtins) throw RegoException.parse(location, "METADATA needs the yaml.unmarshal builtin (rego4k-builtins-yaml)")
        val parsed = try {
            BuiltinContext(builtins).call("yaml.unmarshal", Str(yaml))
        } catch (e: BuiltinException) {
            throw RegoException.parse(location, e.message ?: "yaml: invalid")
        }
        return parsed as? Obj ?: Obj.EMPTY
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

    private val authorRe = Regex("^(.*?)\\s*<([^>]*)>\\s*$")

    /** Normalises annotations to the form that OPA reports. Each author is an object, and a scope is always present. */
    fun normalize(a: Value, defaultScope: String): Value {
        val o = a as? Obj ?: return a
        var out = o
        if (o["scope"] == null) out = out.with(Str("scope"), Str(defaultScope))
        (o["authors"] as? Arr)?.let { authors ->
            out = out.with(Str("authors"), Arr(authors.items.map { au ->
                when (au) {
                    is Str -> authorRe.find(au.value)?.let { m ->
                        val name = m.groupValues[1].trim()
                        Obj(listOfNotNull(name.takeIf { it.isNotEmpty() }?.let { Str("name") to Str(it) }, Str("email") to Str(m.groupValues[2])))
                    } ?: Obj.of("name" to Str(au.value.trim()))
                    else -> au
                }
            }))
        }
        (o["related_resources"] as? Arr)?.let { rr ->
            out = out.with(Str("related_resources"), Arr(rr.items.map { if (it is Str) Obj.of("ref" to it) else it }))
        }
        return out
    }
}
