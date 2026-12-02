package rego4k.lsp.renames

import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range
import org.eclipse.lsp4j.TextEdit
import org.eclipse.lsp4j.WorkspaceEdit
import org.eclipse.lsp4j.jsonrpc.ResponseErrorException
import org.eclipse.lsp4j.jsonrpc.messages.ResponseError
import org.eclipse.lsp4j.jsonrpc.messages.ResponseErrorCode
import rego4k.lsp.indexes.Index
import rego4k.lsp.keywords.keywords
import rego4k.lsp.resolution.Definition
import rego4k.lsp.resolution.Occurrence
import rego4k.lsp.resolution.Target

/**
 * The range of the name at [position] in the file at [uri], or null if the server cannot rename the name (see [rename]).
 */
fun renameRange(index: Index, uri: String, position: Position): Range? = renamable(index, uri, position)?.range

/**
 * The edits of each file that rename the name at [position] in the file at [uri] to [newName]:
 * - A local var: each occurrence of the var in its scope.
 * - The name of an import: the alias, and each var that refers to the import, in the file of the import. An import without an
 *   alias gets the alias [newName]. Thus its path stays, and the rule or the package of the path keeps its name.
 * - A rule, or a path above rules, for example `roles` for `roles.reader` and `roles.writer`: each occurrence of the path
 *   in the workspace, also in the path of an import. An occurrence with a different name stays, for example `r` with
 *   `import data.lib.roles as r`. A string key stays a string, for example `data.lib["admins"]`.
 *
 * The server does not rename a builtin, `input`, `data`, a keyword or a package. The data path of a package can also
 * hold base documents, which the server does not know. The new name must be a var name, and not a keyword, `_`, `data` or `input`.
 *
 * Throws a [ResponseErrorException] if the server cannot rename the name, or if [newName] is not correct. It also throws if
 * the name is a rule and a file of the workspace does not parse, because such a file can have occurrences of the rule.
 */
fun rename(index: Index, uri: String, position: Position, newName: String): WorkspaceEdit {
    if (!VAR_NAME.matches(newName) || newName in keywords + listOf("_", "data", "input")) {
        throw error(ResponseErrorCode.InvalidParams, "\"$newName\" is not a correct name: use a var name that is not a keyword, _, data or input")
    }
    val occurrence = renamable(index, uri, position) ?: throw error(ResponseErrorCode.RequestFailed, "the server cannot rename the name at this position")
    val target = occurrence.target
    val import = occurrence.import
    val edits = when {
        import != null -> {
            val uses = index.occurrencesOf(target).filter { it.uri == occurrence.uri && it.import == import }.map { it.uri to TextEdit(it.range, newName) }
            val end = index.source(occurrence.uri)!!.position(import.span!!.end)
            uses + listOfNotNull((occurrence.uri to TextEdit(Range(end, end), " as $newName")).takeIf { import.alias == null })
        }
        target is Target.DataPath -> {
            if (index.unparsed.isNotEmpty()) throw error(ResponseErrorCode.RequestFailed, "the server cannot rename a rule while a file does not parse: ${index.unparsed.first()}")
            index.occurrencesOf(target).filter { name(index, it) == target.keys.last() }.map { occurrence ->
                val quoted = index.source(occurrence.uri)!!.text(occurrence.range).first() in "\"`"
                occurrence.uri to TextEdit(occurrence.range, if (quoted) "\"$newName\"" else newName)
            }
        }
        else -> index.occurrencesOf(target).map { it.uri to TextEdit(it.range, newName) }
    }
    return WorkspaceEdit(edits.distinct().groupBy({ it.first }, { it.second }))
}

private val VAR_NAME = Regex("[A-Za-z_][A-Za-z0-9_]*")

/** The occurrence at [position] in the file at [uri], if the server can rename it (see [rename]). */
private fun renamable(index: Index, uri: String, position: Position): Occurrence? {
    val occurrence = index.at(uri, position) ?: return null
    val renamable = when (val target = occurrence.target) {
        is Target.LocalVar -> true
        is Target.BuiltinFunction -> false
        // The name must be the last key of the path. The keyword `else` of a rule is not.
        is Target.DataPath -> occurrence.import != null || (name(index, occurrence) == target.keys.last() && isRulePath(target, index))
    }
    return occurrence.takeIf { renamable }
}

/** True if the rules have the path [target] or a path below it, and no package does. */
private fun isRulePath(target: Target.DataPath, index: Index): Boolean {
    val definitions = index.definitionsUnder(target.keys)
    return definitions.isNotEmpty() && definitions.all { it is Definition.Rule }
}

/** The name in the source of [occurrence], without the quotes of a string key. */
private fun name(index: Index, occurrence: Occurrence): String =
    index.source(occurrence.uri)!!.text(occurrence.range).removeSurrounding("\"").removeSurrounding("`")

private fun error(code: ResponseErrorCode, message: String) = ResponseErrorException(ResponseError(code, message, null))
