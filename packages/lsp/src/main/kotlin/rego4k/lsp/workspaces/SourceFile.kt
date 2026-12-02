package rego4k.lsp.workspaces

import org.eclipse.lsp4j.Position
import org.eclipse.lsp4j.Range
import rego4k.ast.sources.Location
import rego4k.ast.sources.Span

/**
 * The text of a Rego file, with its [uri]. It converts the positions of rego4k to the positions of the LSP.
 *
 * rego4k gives a 1-based row and a 1-based column, which counts the UTF-16 characters of a Kotlin string. The LSP gives a
 * 0-based line and a 0-based character, which also counts UTF-16 characters (the default position encoding of the LSP).
 */
class SourceFile(val uri: String, val text: String) {
    private val lineStarts: IntArray by lazy {
        val starts = mutableListOf(0)
        text.forEachIndexed { i, c -> if (c == '\n') starts += i + 1 }
        starts.toIntArray()
    }

    /** The position of the character at [offset] in [text]. */
    fun position(offset: Int): Position {
        var line = lineStarts.binarySearch(offset)
        if (line < 0) line = -line - 2
        return Position(line, offset - lineStarts[line])
    }

    /** The offset in [text] of [position]. A position after the end of its line is the end of the line. */
    fun offset(position: Position): Int {
        val lineStart = lineStarts.getOrElse(position.line) { return text.length }
        val lineEnd = lineStarts.getOrNull(position.line + 1)?.minus(1) ?: text.length
        return minOf(lineStart + position.character, lineEnd)
    }

    /** The text in [range]. */
    fun text(range: Range): String = text.substring(offset(range.start), offset(range.end))

    /** The range of the text of [span]. */
    fun range(span: Span): Range = Range(position(span.start), position(span.end))

    /**
     * The range of the node at [location]. The location of a term holds its source text, so the range ends after the text.
     * The location of an error can have no text. Then the range holds the word at the location, or one character.
     * A location outside the text (for example row 0 of "empty module") gives the start of the text.
     */
    fun range(location: Location): Range {
        val start = offset(location)
        val wordEnd = (start until text.length).firstOrNull { !text[it].isLetterOrDigit() && text[it] != '_' } ?: text.length
        val length = location.text.length.takeIf { it > 0 } ?: (wordEnd - start).takeIf { it > 0 } ?: minOf(1, text.length - start)
        return Range(position(start), position(start + length))
    }

    private fun offset(location: Location): Int {
        if (location.row < 1) return 0
        val lineStart = lineStarts.getOrElse(location.row - 1) { return text.length }
        return minOf(lineStart + maxOf(location.col - 1, 0), text.length)
    }
}
