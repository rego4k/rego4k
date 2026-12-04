package rego4k.debugger.pages

import rego4k.debugger.models.Action
import rego4k.debugger.models.ExplorerRow
import rego4k.debugger.models.FileKind
import rego4k.debugger.models.FileRow
import rego4k.debugger.models.FolderRow
import rego4k.debugger.signals.SourceFile
import rego4k.debugger.signals.folders
import rego4k.optins.Rego4kVolatile

/**
 * The rows of an explorer of the [files]: each folder with its folders first, then its files, in the order of their
 * names. The rows in a [closed] folder do not show. The file at the index [focus] of [files] is focused, and the files at
 * the indexes in [removed] are removed (see [FileRow]).
 *
 * The description of an example input, `examples/<name>.md`, has no row of its own while its example input is in
 * [files]: the editor shows the description above the example input (see `ExampleDescription`). The row of the example
 * input is focused while its description is focused.
 * - [focusFile] gives the action of the file at an index of [files].
 * - [toggleFolder] gives the action of the folder at an index of [folders], or null if the folder stays open, for
 *   example in a read-only explorer.
 */
@Rego4kVolatile fun explorerRows(
    files: List<SourceFile>,
    focus: Int,
    closed: Set<List<String>>,
    removed: Set<Int>,
    focusFile: (Int) -> Action,
    toggleFolder: (Int) -> Action?,
): List<ExplorerRow> {
    val rows = ArrayList<ExplorerRow>()
    val folders = folders(files)
    val described = files.filter { it.isExample }.map { it.descriptionName }.toSet()
    val focused = files.getOrNull(focus)
    fun add(folder: List<String>) {
        folders.forEachIndexed { i, child ->
            if (child.size != folder.size + 1 || child.take(folder.size) != folder) return@forEachIndexed
            val open = child !in closed
            rows += FolderRow(folder.size, child.last(), open, toggleFolder(i))
            if (open) add(child)
        }
        files.withIndex().filter { it.value.folder == folder && it.value.name !in described }.sortedBy { it.value.name.substringAfterLast('/') }.forEach { (i, file) ->
            val kind = when {
                file.isData -> FileKind.DATA
                file.isExample -> FileKind.EXAMPLE
                file.isExampleDescription -> FileKind.DESCRIPTION
                else -> FileKind.MODULE
            }
            rows += FileRow(folder.size, file.name.substringAfterLast('/'), kind, i == focus || (file.isExample && focused?.name == file.descriptionName), i in removed, focusFile(i))
        }
    }
    add(emptyList())
    return rows
}
