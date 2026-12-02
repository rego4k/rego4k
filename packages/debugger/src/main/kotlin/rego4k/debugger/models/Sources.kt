package rego4k.debugger.models

/**
 * The explorer of the files, as in an IDE: a tree of folders with the files in them, in [rows] from the top down. A
 * module is in the folder of its package, and a data file in the folder of its path in the data document. In a replay,
 * the first row is the query. While the page edits, [add] adds a module and [remove] removes the focused file. Else
 * they are null.
 *
 * ```text
 * app/                   FolderRow, depth 0
 *   policy.rego          FileRow, depth 1: package app
 * billing/               FolderRow, depth 0
 *   data.json            FileRow, depth 1: data.billing
 * data.json              FileRow, depth 0: data
 * ```
 */
class Explorer(val rows: List<ExplorerRow>, val add: Action?, val remove: Action?)

/** A row of an [Explorer], at its [depth] in the tree, with its [name]. */
sealed interface ExplorerRow {
    val depth: Int
    val name: String
}

/** A folder: a part of a package path. If it is [open], the rows of its folders and its files come below it. */
class FolderRow(override val depth: Int, override val name: String, val open: Boolean, val toggle: Action) : ExplorerRow

/** A file of the [kind], with the last part of its path as its [name]. The [focused] file shows in the main pane. */
class FileRow(override val depth: Int, override val name: String, val kind: FileKind, val focused: Boolean, val focus: Action) : ExplorerRow

/** The kind of a file of the [Explorer]. */
enum class FileKind {
    /** A Rego module. */
    MODULE,

    /** A data file, `data.json`. */
    DATA,

    /** The query, in a replay. */
    QUERY,
}

/** The source of the focused file in a replay, as code with line numbers. */
class CodeView(val lines: List<CodeLine>)

/**
 * A line [row] (1-based) of the code view. Its text is [before], then [marked], then [after], as coloured spans of
 * Rego with no errors. [marked] is the source text of the current step, or null if the step is not on this line.
 * - [current]: the current step is on this line.
 * - [breakpoint]: the line has a breakpoint. [toggle] sets or removes it.
 * - [skipped]: at an `Index` step, the rule index skips the rule on this line.
 */
class CodeLine(
    val row: Int,
    val before: List<Span>,
    val marked: List<Span>?,
    val after: List<Span>,
    val current: Boolean,
    val breakpoint: Boolean,
    val skipped: Boolean,
    val toggle: Action,
)

/** The editors before a replay: the focused [file] (a module or a data file) and the [input]. */
class Editors(val file: EditorText, val input: EditorText)

/**
 * The text of an editor of the [field], in [spans] with the classes of their tokens, and the [errors] of the text, for
 * example the parse errors of a module with OPA's messages. A span holds an error if the error is at its position.
 * If [readOnly], the editor does not change the text, for example the query in a replay.
 */
class EditorText(val field: Field, val spans: List<Span>, val errors: List<String>, val readOnly: Boolean)

/** A part of a text: a token of the class [token], or the text between two tokens if [token] is null. */
class Span(val text: String, val token: TokenClass?, val error: String?)

/** The class of a token of Rego or JSON. A component gives each class a color, for example with its [cssClass]. */
enum class TokenClass {
    KEYWORD,
    STRING,
    NUMBER,
    COMMENT,
    VAR,
    OPERATOR,
    PUNCTUATION,
    ILLEGAL,
    ;

    /** The CSS class of the token, for example `tok-keyword`. */
    val cssClass: String get() = "tok-${name.lowercase()}"
}
