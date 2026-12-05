package rego4k.formatter

import rego4k.ast.sources.Location
import rego4k.optins.Rego4kVolatile

/**
 * A location in the form of OPA's AST: the 1-based [row] and [col], the [offset] in the source, and the source [text] of
 * the node. OPA's formatter reads these locations to keep the line breaks of the source.
 *
 * A node that OPA's parser makes without a location gets a default location in OPA's formatter ([isDefault]): row 1,
 * column 1. A location that has only a row, for example the row of a closing bracket, has the offset -1 and no text.
 */
@Rego4kVolatile class Loc(val row: Int, val col: Int, val offset: Int, val text: String, val isDefault: Boolean = false) {
    /** The row of the last line of [text] (OPA's `location.EndOf`). */
    val endRow: Int get() = row + text.count { it == '\n' }

    companion object {
        val DEFAULT = Loc(1, 1, -1, "", isDefault = true)

        /** A location with only a [row] (OPA's `&ast.Location{Row: row}`). */
        fun ofRow(row: Int) = Loc(row, 0, -1, "")
    }
}

/** The source text of a module. It converts the locations of rego4k to [Loc]s. */
@Rego4kVolatile class Source(val text: String) {
    private val lineStarts: IntArray = buildList {
        add(0)
        text.forEachIndexed { i, c -> if (c == '\n') add(i + 1) }
    }.toIntArray()

    /** The offset of the 1-based [row] and [col]. */
    fun offset(row: Int, col: Int): Int = lineStarts[row - 1] + col - 1

    /** The [Loc] of a node at [location], with the text of the location. A node without a location gets [Loc.DEFAULT]. */
    fun loc(location: Location?): Loc =
        if (location == null) Loc.DEFAULT else Loc(location.row, location.col, offset(location.row, location.col), location.text.toString())

    /**
     * The location [loc] of a term, with the parentheses around the term. As in OPA's AST, the location of a term in
     * parentheses starts at its `(`. The parentheses of a call are not parentheses around its argument.
     */
    fun withParentheses(loc: Loc): Loc {
        if (loc.isDefault || loc.offset < 0) return loc
        var start = loc.offset
        var end = loc.offset + loc.text.length
        while (true) {
            val open = previousNonSpace(start)
            val close = nextNonSpace(end)
            if (open < 0 || text[open] != '(' || close >= text.length || text[close] != ')') break
            val beforeOpen = text.getOrNull(open - 1)
            if (beforeOpen != null && (beforeOpen.isLetterOrDigit() || beforeOpen in "_])\"`")) break
            start = open
            end = close + 1
        }
        return if (start == loc.offset) loc else loc(start, end)
    }

    private fun previousNonSpace(offset: Int): Int {
        var i = offset - 1
        while (i >= 0 && text[i].isWhitespace()) i--
        return i
    }

    private fun nextNonSpace(offset: Int): Int {
        var i = offset
        while (i < text.length && text[i].isWhitespace()) i++
        return i
    }

    /**
     * The [Loc] of the text from [start] to [end]. The location of a term in parentheses keeps the row and the column of
     * the inner term, but its text spans the parentheses. Thus `offset + text.length` of such a value can reach past the
     * end of the source, for example in `r := (1 < 3)` without a line break after it. The end clamps to the source.
     */
    fun loc(start: Int, end: Int): Loc {
        var line = lineStarts.binarySearch(start)
        if (line < 0) line = -line - 2
        return Loc(line + 1, start - lineStarts[line] + 1, start, text.substring(start, minOf(end, text.length)))
    }
}

/**
 * The row of the [closeChar] that closes the first [openChar] in the text of [loc] (OPA's `closingLoc`). If [skipOpen] is
 * not 0, the search starts after the [skipClose] that closes the first [skipOpen], for example after the arguments of a
 * function head. If no character closes it, the row is -1.
 */
@Rego4kVolatile fun closingLoc(skipOpen: Char, skipClose: Char, openChar: Char, closeChar: Char, loc: Loc): Loc {
    val text = loc.text
    var i = 0
    var offset = 0
    if (skipOpen != NO_CHAR) {
        val skipped = skipPast(skipOpen, skipClose, text)
        i = skipped.first
        offset = skipped.second
    }
    while (i < text.length && text[i] != openChar) i++
    if (i >= text.length) return Loc.ofRow(-1)
    var state = 1
    while (state > 0) {
        i++
        if (i >= text.length) return Loc.ofRow(-1)
        when (text[i]) {
            openChar -> state++
            closeChar -> state--
            '\n' -> offset++
        }
    }
    return Loc.ofRow(loc.row + offset)
}

/** The character that means "no character" for [closingLoc]. */
@Rego4kVolatile const val NO_CHAR = '\u0000'

/** The index after the [closeChar] that closes the first [openChar] of [text], and the number of line breaks before it. */
private fun skipPast(openChar: Char, closeChar: Char, text: String): Pair<Int, Int> {
    var i = 0
    while (i < text.length && text[i] != openChar) i++
    var state = 1
    var offset = 0
    while (state > 0) {
        i++
        if (i >= text.length) return i to offset
        when (text[i]) {
            openChar -> state++
            closeChar -> state--
            '\n' -> offset++
        }
    }
    return i to offset
}
