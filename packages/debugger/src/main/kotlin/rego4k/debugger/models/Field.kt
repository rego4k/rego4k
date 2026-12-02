package rego4k.debugger.models

/**
 * A text field of the page, bound to the Datastar [signal] of the same text (see `rego4k.debugger.signals.Signals`).
 * A component binds an `input` or a `textarea` to a field with `bind` (see `rego4k.debugger.components`).
 */
enum class Field(val signal: String) {
    /** The query. */
    QUERY("query"),

    /** The path of the file in the editor, for example `billing/policy.rego`. */
    FILE_NAME("fileName"),

    /** The text of the file in the editor: a module, or a data file as JSON text. */
    EDITOR("editor"),

    /** The input document, as JSON text. An empty text is no input. */
    INPUT("input"),
}
