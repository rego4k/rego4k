package rego4k.debugger.components

import rego4k.optins.Rego4kVolatile

/** A part of the page. Its element has the [id] `part-<name>`, so that a response can patch it. */
@Rego4kVolatile enum class Part {
    TOOLBAR, MESSAGES, CATALOG, EXPLORER, SOURCE, STEP, BINDINGS, INPUT, OUTPUT, DATA, RESULT, TRACE, BREAKPOINTS, TOOLS;

    val id: String get() = "part-${name.lowercase()}"
}
