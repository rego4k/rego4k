package rego4k.server.shaking.pages

import rego4k.bundles.shaking.dryruns.DryRunFile
import rego4k.bundles.shaking.dryruns.LineChange
import rego4k.debugger.colours.jsonLines
import rego4k.debugger.colours.regoLines
import rego4k.debugger.models.CodeLine
import rego4k.debugger.models.CodeView
import rego4k.debugger.models.Span

/**
 * The code view of the dry run of the [file]: each line of the original text with its row, each deleted line marked as
 * deleted, and each added line of the shaken text at its place, marked as added. The rows of the added lines are their
 * rows in the shaken text.
 */
fun dryRunView(file: DryRunFile): CodeView {
    val original = colouredLines(file.path, file.original)
    val shaken = colouredLines(file.path, file.shaken.orEmpty())
    return CodeView(
        file.lines.map { line ->
            when (line.change) {
                LineChange.KEPT -> codeLine(line.row!!, original[line.row!! - 1], deleted = false, added = false)
                LineChange.DELETED -> codeLine(line.row!!, original[line.row!! - 1], deleted = true, added = false)
                LineChange.ADDED -> codeLine(line.shakenRow!!, shaken[line.shakenRow!! - 1], deleted = false, added = true)
            }
        },
    )
}

/** The code view of the shaken text of the [file], which must not be removed. */
fun shakenView(file: DryRunFile): CodeView {
    val text = file.shaken!!.removeSuffix("\n")
    return CodeView(colouredLines(file.path, text).mapIndexed { i, spans -> codeLine(i + 1, spans, deleted = false, added = false) })
}

/** A read-only line of the code view: no current step, no breakpoint. */
private fun codeLine(row: Int, spans: List<Span>, deleted: Boolean, added: Boolean) =
    CodeLine(row, spans, null, emptyList(), current = false, breakpoint = false, skipped = false, deleted = deleted, added = added, toggle = null)

/**
 * The coloured spans of each line of the [text] of the file at the [path]: Rego for a module, JSON for a JSON data file.
 * A YAML data file has no colours.
 */
private fun colouredLines(path: String, text: String): List<List<Span>> = when {
    path.endsWith(".rego") -> regoLines(text)
    path.endsWith(".json") -> jsonLines(text)
    else -> text.split('\n').map { listOf(Span(it, null, null)) }
}
