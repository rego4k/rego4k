package rego4k.debugger.components

/** A part of the page. Its element has the [id] `part-<name>`, so that a response can patch it. */
internal enum class Part {
    TOOLBAR, MESSAGES, CATALOG, EXPLORER, SOURCE, STEP, BINDINGS, INPUT, OUTPUT, DATA, RESULT, TRACE;

    val id: String get() = "part-${name.lowercase()}"
}
