package rego4k.formatter

import rego4k.ast.Expr
import rego4k.ast.sources.Comment
import rego4k.ast.terms.Term
import rego4k.optins.Rego4kVolatile

/**
 * The comments that a writer has not written yet, in the order of the source. Each function of the writer takes these
 * comments and gives the comments that remain, as in OPA's formatter.
 */
@Rego4kVolatile typealias Comments = List<Comment>

/**
 * OPA's `unexpectedCommentError`: a comment at a place where the formatter cannot keep it, for example inside a
 * collection on one line. A caller can catch it and write the source text of the node as it is. [comments] are the
 * comments that remain, as the function that failed gives them.
 */
@Rego4kVolatile class UnexpectedComment(val comments: Comments) : RuntimeException(null, null, false, false)

/**
 * The output of the formatter and the state of its layout: the indentation [level], whether a line is open ([inline]),
 * and the comment that must come at the end of the current line ([beforeEnd]). The writers of the nodes are extension
 * functions in the other files of this package. They have the names of the functions of OPA's `format.go`.
 */
@Rego4kVolatile class Layout(val source: Source, val options: ModuleOptions) {
    private val buf = StringBuilder()
    var level = 0
    var inline = false
    var beforeEnd: Comment? = null
    private var delay = false
    var writeCommentOnFinalLine = false

    /** An expression whose terms the next [writeExpr] of it puts in parentheses. */
    var parenExpr: Expr? = null

    /** A term that the next write of it puts in parentheses. */
    var parenTerm: Term? = null

    /**
     * The location that replaces the location of each node while it is set. OPA's parser gives one location to all the
     * nodes of the head of a rule of a more body (`p if { a } { b }`), and of the body of an `else` without braces.
     */
    var overrideLoc: Loc? = null

    val length: Int get() = buf.length

    /** The text of the output (OPA's `squashTrailingNewlines`: at most one line break at the end). */
    fun text(): String = if (buf.endsWith("\n")) buf.trimEnd('\n').toString() + "\n" else buf.toString()

    fun truncate(length: Int) = buf.setLength(length)

    fun write(s: String) {
        buf.append(s)
    }

    /** Starts a line with the indentation of the current level. */
    fun startLine() {
        inline = true
        repeat(level) { write("\t") }
    }

    /** Ends the line, with the comment of [beforeEnd] if a sequence did not delay it. */
    fun endLine() {
        inline = false
        val comment = beforeEnd
        if (comment != null && !delay) {
            write(" " + comment.string)
            beforeEnd = null
        }
        delay = false
        write("\n")
    }

    /** Writes a blank line. If a line is open, ends it first. */
    fun blankLine() {
        if (inline) endLine()
        write("\n")
    }

    fun writeLine(s: String) {
        if (!inline) startLine()
        write(s)
        endLine()
    }

    fun startMultilineSeq() {
        endLine()
        up()
        startLine()
    }

    fun up() {
        level++
    }

    fun down() {
        if (level == 0) throw FormatException("negative indentation level")
        level--
    }

    fun delayBeforeEnd() {
        delay = true
    }

    /** Registers [c] for the end of the current line. If a comment is already registered, the new comment is unexpected. */
    fun beforeLineEnd(c: Comment?, remaining: Comments) {
        if (beforeEnd != null) {
            if (c == null) return
            beforeEnd = null
            throw UnexpectedComment(remaining)
        }
        beforeEnd = c
    }

    /** The location of [t] in the form of OPA's AST. */
    fun loc(t: Term): Loc = overrideLoc ?: source.withParentheses(source.loc(t.location))

    /** The location of [e] in the form of OPA's AST. */
    fun loc(e: Expr): Loc = overrideLoc ?: source.loc(e.location)
}

/** The comment as OPA writes it: `#` and its text. */
@Rego4kVolatile val Comment.string: String get() = "#$text"

/** The comments before the [row], the comment on the row, and the comments after the row (OPA's `partitionComments`). */
@Rego4kVolatile fun partitionComments(comments: Comments, row: Int): Triple<Comments, Comment?, Comments> {
    val before = comments.filter { it.location.row < row }
    val at = comments.lastOrNull { it.location.row == row }
    val after = comments.filter { it.location.row > row }
    return Triple(before, at, after)
}

/** Writes the comments before the row of [loc], and registers the comment on that row for the end of the line. */
@Rego4kVolatile fun Layout.insertComments(comments: Comments, loc: Loc): Comments {
    val (before, at, after) = partitionComments(comments, loc.row)
    writeComments(before)
    if (before.isNotEmpty() && loc.row - before.last().location.row > 1) blankLine()
    beforeLineEnd(at, after)
    return after
}

/** Writes [comments], each on its own line. A blank line separates two comments that have a blank line between them. */
@Rego4kVolatile fun Layout.writeComments(comments: Comments) {
    var inMetadataBlock = false
    comments.forEachIndexed { i, c ->
        if (i > 0) {
            val l = c.location.row - comments[i - 1].location.row
            if (l > 1) {
                blankLine()
                inMetadataBlock = false
            } else if (l == 1 && inMetadataBlock && c.isMetadata) {
                blankLine()
            }
        }
        if (c.isMetadata) inMetadataBlock = true
        writeLine(c.string)
    }
}

/** True if the comment starts a `# METADATA` block (OPA's `IsMetadataComment`). */
private val Comment.isMetadata: Boolean get() = location.col == 1 && text.trim().startsWith("METADATA")
