package rego4k.debugger.pages

import rego4k.ast.sources.Location
import rego4k.debugger.colours.jsonLines
import rego4k.debugger.colours.regoLines
import rego4k.debugger.models.Action
import rego4k.debugger.models.CodeLine
import rego4k.debugger.models.CodeView
import rego4k.debugger.models.Span
import rego4k.debugger.signals.SourceFile
import rego4k.optins.Rego4kVolatile

/**
 * The [source] as coloured lines: Rego for a module, JSON for a data file and an example input.
 * - If the [current] step is in the source, its line is current, and its text is marked.
 * - The rows of the [breakpoints] have a breakpoint, and the rule index skips the rules on the [skipped] rows.
 * - [toggle] gives the action that sets or removes the breakpoint of a row, or null if the code view is read-only.
 */
@Rego4kVolatile fun codeView(source: SourceFile, current: Location?, breakpoints: Set<Int>, skipped: Set<Int>, toggle: (Int) -> Action?): CodeView {
    val here = current?.takeIf { it.file == source.name }
    val coloured = if (source.isModule) regoLines(source.text) else jsonLines(source.text)
    return CodeView(
        source.text.split("\n").mapIndexed { i, text ->
            val row = i + 1
            val mark = here?.takeIf { it.row == row }?.let { location ->
                val start = (location.col - 1).coerceIn(0, text.length)
                start until (start + maxOf(1, location.text.toString().lineSequence().first().length)).coerceAtMost(text.length)
            }
            CodeLine(
                row = row,
                before = mark?.let { coloured[i].cut(0, it.first) } ?: coloured[i],
                marked = mark?.let { coloured[i].cut(it.first, it.last + 1) },
                after = mark?.let { coloured[i].cut(it.last + 1, text.length) } ?: emptyList(),
                current = mark != null,
                breakpoint = row in breakpoints,
                skipped = row in skipped,
                deleted = false,
                added = false,
                toggle = toggle(row),
            )
        },
    )
}

/** The parts of the [Span]s of a line from the column [from] (inclusive) to [to] (exclusive), both from 0. */
private fun List<Span>.cut(from: Int, to: Int): List<Span> {
    var start = 0
    return mapNotNull { span ->
        val length = span.text.length
        val part = span.text.substring((from - start).coerceIn(0, length), (to - start).coerceIn(0, length))
        start += length
        part.takeIf { it.isNotEmpty() }?.let { Span(it, span.token, span.error) }
    }
}
