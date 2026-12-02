package rego4k.debugger.models

/**
 * The tabs of the sources: one for each module, and in a replay one for the query. While the page edits, [add] adds a
 * module and [remove] removes the module of the editors. Else they are null.
 */
class Tabs(val tabs: List<Tab>, val add: Action?, val remove: Action?)

/** A tab with the file [name] of its source. The [active] tab shows its source. [select] shows the source of the tab. */
class Tab(val name: String, val active: Boolean, val select: Action)

/** The source of the active tab in a replay, as code with line numbers. */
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

/** The editors before a replay: the [module] of the tab, the [input] and the [data]. */
class Editors(val module: EditorText, val input: EditorText, val data: EditorText)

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
