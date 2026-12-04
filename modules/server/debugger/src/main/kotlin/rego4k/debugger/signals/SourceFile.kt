package rego4k.debugger.signals

import rego4k.encodings.JsonReader
import rego4k.parser.grammar.RegoTokenKind
import rego4k.parser.grammar.RegoTokens
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile
import java.security.MessageDigest

/**
 * A file of the page, as in a bundle: its path [name], for example `billing/policy.rego`, and its [text]. A file is a
 * data file (see [isData]), an example input (see [isExample]), the description of an example input (see
 * [isExampleDescription]) or a Rego module. The query is a file with the name "",
 * as in the locations of its steps.
 */
data class SourceFile(val name: String, val text: String) {
    /** True for a data file: `data.json` in any directory, as in a bundle. */
    val isData: Boolean get() = name.substringAfterLast('/') == DATA_FILE

    /**
     * True for an example input: a JSON file `<name>.input.json` in a directory `examples`, for example
     * `examples/admin.input.json` or `billing/examples/large.input.json`. OPA ignores such a file in a bundle.
     */
    val isExample: Boolean get() = name.split('/').let { it.size >= 2 && it[it.size - 2] == EXAMPLES && it.last().endsWith(EXAMPLE_SUFFIX) }

    /**
     * The SHA-256 of the text as the page shows it, in hexadecimal: a JSON document in the pretty form (see
     * [prettyJson]), and a module as it is. Thus a change of the format of a JSON document does not change the hash.
     * The page keeps the hash of each file that it reads from a catalog, to find the files that the user changed, and
     * a catalog compares it with the file now (see `WritableCatalog`).
     */
    val hash: String get() = MessageDigest.getInstance("SHA-256").digest((if (isModule) text else prettyJson(text)).toByteArray())
        .joinToString("") { "%02x".format(it) }

    /**
     * True for the description of an example input: a Markdown file `<name>.md` in a directory `examples`, next to the
     * example input `<name>.input.json`. OPA ignores such a file in a bundle.
     */
    val isExampleDescription: Boolean get() = name.split('/').let { it.size >= 2 && it[it.size - 2] == EXAMPLES && it.last().endsWith(DESCRIPTION_SUFFIX) }

    /**
     * The path of the description of this example input: `<name>.md` next to it, for example `examples/admin.md` for
     * `examples/admin.input.json`.
     */
    val descriptionName: String get() = name.removeSuffix(EXAMPLE_SUFFIX) + DESCRIPTION_SUFFIX

    /** True for a Rego module: a file that is not a data file, not an example input and not a description. */
    val isModule: Boolean get() = !isData && !isExample && !isExampleDescription

    /**
     * The name of an example input, for example `admin` for `examples/admin.input.json`, or of the example input of a
     * description, for example `admin` for `examples/admin.md`.
     */
    val exampleName: String get() = name.substringAfterLast('/').removeSuffix(EXAMPLE_SUFFIX).removeSuffix(DESCRIPTION_SUFFIX)

    /**
     * The folder of the file in the explorer of the page: for a data file, the path of its directory, which is its
     * path in the data document. For an example input, the path of its directory. For a module, the package path. A
     * module with no package that the scanner can read is at the root.
     *
     * ```text
     * billing/data.json        ["billing"]
     * policy.rego              ["app", "rules"], if the module has `package app.rules`
     * ```
     */
    val folder: List<String> get() = if (isModule) packagePath(text) else name.split('/').dropLast(1).filter { it.isNotEmpty() }

    companion object {
        /** The name of a data file. */
        const val DATA_FILE = "data.json"

        /** The name of the directory of the example inputs. */
        const val EXAMPLES = "examples"

        /** The end of the name of an example input. */
        const val EXAMPLE_SUFFIX = ".input.json"

        /** The end of the name of the description of an example input. */
        const val DESCRIPTION_SUFFIX = ".md"
    }
}

/**
 * The package path of the Rego [text], from its tokens: the vars and the strings of the ref after the keyword
 * `package`, on the same line. For example, `package a.b["c d"]` gives `["a", "b", "c d"]`. No package gives no path.
 */
@Rego4kVolatile fun packagePath(text: String): List<String> {
    val tokens = RegoTokens.of(text).filter { it.kind != RegoTokenKind.COMMENT }
    val start = tokens.indexOfFirst { it.kind == RegoTokenKind.KEYWORD && text.substring(it.start, it.end) == "package" }
    if (start < 0) return emptyList()
    val path = ArrayList<String>()
    var end = tokens[start].end
    for (token in tokens.drop(start + 1)) {
        val part = text.substring(token.start, token.end)
        if ('\n' in text.substring(end, token.start)) break
        when {
            token.kind == RegoTokenKind.VAR -> path += part
            token.kind == RegoTokenKind.STRING && part.startsWith('"') -> path += (JsonReader.parse(part) as Str).value
            token.kind == RegoTokenKind.PUNCTUATION && part in PATH_PUNCTUATION -> {}
            else -> break
        }
        end = token.end
    }
    return path
}

/** The punctuation between the parts of a package path. */
private val PATH_PUNCTUATION = setOf(".", "[", "]")
