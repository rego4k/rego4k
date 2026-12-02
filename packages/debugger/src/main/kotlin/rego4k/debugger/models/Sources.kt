package rego4k.debugger.models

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

/**
 * The editors before a replay: the focused [file] (a module, a data file or an example input) and the [input]. The
 * [examples] are the example inputs of the files.
 */
class Editors(val file: EditorText, val input: EditorText, val examples: List<Example>)

/** An example input with its [name]. [select] copies it into the editor of the input. */
class Example(val name: String, val select: Action)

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
