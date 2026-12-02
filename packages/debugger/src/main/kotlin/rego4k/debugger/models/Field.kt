package rego4k.debugger.models

/**
 * A text field of the page, bound to the Datastar [signal] of the same text (see `rego4k.debugger.signals.Signals`).
 * A component binds an `input` or a `textarea` to a field with `bind` (see `rego4k.debugger.components`).
 */
enum class Field(val signal: String) {
    /** The query. */
    QUERY("query"),

    /** The file name of the module in the editor. */
    MODULE_NAME("moduleName"),

    /** The text of the module in the editor. */
    EDITOR("editor"),

    /** The input document, as JSON text. An empty text is no input. */
    INPUT("input"),

    /** The base data, as JSON text. An empty text is `{}`. */
    DATA("data"),
}
