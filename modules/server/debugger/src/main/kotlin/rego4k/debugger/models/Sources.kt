package rego4k.debugger.models

/** The source of a file as code with line numbers, for example the focused file in a replay. */
class CodeView(val lines: List<CodeLine>)

/**
 * A line [row] (1-based) of the code view. Its text is [before], then [marked], then [after], as coloured spans of
 * Rego with no errors. [marked] is the source text of the current step, or null if the step is not on this line.
 * - [current]: the current step is on this line.
 * - [breakpoint]: the line has a breakpoint. [toggle] sets or removes it. It is null if the line cannot have a
 *   breakpoint, for example in a read-only code view.
 * - [skipped]: at an `Index` step, the rule index skips the rule on this line.
 * - [deleted] and [added]: a comparison of two texts deletes the line of the first text, or adds the line of the second
 *   text, for example the dry run of tree shaking in `rego4k-server-shaking`. The [row] of an added line is its row in the
 *   second text.
 */
class CodeLine(
    val row: Int,
    val before: List<Span>,
    val marked: List<Span>?,
    val after: List<Span>,
    val current: Boolean,
    val breakpoint: Boolean,
    val skipped: Boolean,
    val deleted: Boolean,
    val added: Boolean,
    val toggle: Action?,
)

/**
 * The editors before a replay: the focused [file] (a module, a data file, an example input or a description) at its
 * [path], and the [input]. The [examples] are the example inputs of the files. [format] formats the JSON documents of
 * the editors. The [description] shows above the editor of an example input and of its description, or it is null.
 */
class Editors(val path: String, val file: EditorText, val input: EditorText, val examples: List<Example>, val format: Action, val description: ExampleDescription?)

/**
 * The description of the [example] input, above the editor. The explorer has no row for a description (see
 * `rego4k.debugger.pages.explorerRows`), so the user reads and edits it here:
 * - While the editor shows the example input, [html] is the HTML of its Markdown description, or null if it has none
 *   (see `rego4k.debugger.inputs.descriptionHtml`). [action] opens the description in the editor. If the example has
 *   no description, the action adds an empty one.
 * - While the editor shows the description, it is [editing], [html] is null, and [action] shows the example input again.
 */
class ExampleDescription(val example: String, val html: String?, val editing: Boolean, val action: Action)

/**
 * An example input with its [name]. [select] copies it into the editor of the input. The example is [selected] if the
 * input has its JSON document now. The [description] is the HTML of the Markdown description of the example, or null
 * if it has none (see `rego4k.debugger.inputs.descriptionHtml`). The HTML escapes the HTML of the Markdown.
 */
class Example(val name: String, val select: Action, val selected: Boolean, val description: String?)

/**
 * The [text] of an editor of the [field] in the [language], in [spans] with the classes of their tokens, and the
 * [errors] of the text, for example the parse errors of a module with OPA's messages. Each of the [marks] is the
 * offset of an error in the text, with its message. The span at the offset holds the error. If [readOnly], the editor
 * does not change the text, for example the query in a replay.
 */
class EditorText(
    val field: Field,
    val language: Language,
    val text: String,
    val spans: List<Span>,
    val errors: List<String>,
    val marks: Map<Int, String>,
    val readOnly: Boolean,
)

/** The language of the text of an editor. The browser colours the text in this language at each key. */
enum class Language {
    REGO,
    JSON,

    /** Text with no tokens, for example the Markdown of the description of an example input. */
    TEXT,
}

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
