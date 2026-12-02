package rego4k.debugger.components

import kotlinx.html.FlowContent
import kotlinx.html.div
import kotlinx.html.id
import kotlinx.html.spellCheck
import kotlinx.html.textArea
import rego4k.debugger.models.Action
import rego4k.debugger.models.EditorText

/**
 * The editor of the [text]: a `textarea` over the coloured text of the [components]. The browser edits the text in the
 * `textarea`, which has transparent text and a visible caret. The coloured text below it shows the same text, with the
 * same font. A change of the text posts it to the server after 200 ms without a change. The response patches only the
 * coloured text and the errors (see [colours] and [errors]), not the signals, so that it does not change the text
 * while the user writes.
 *
 * The `textarea` has the id of the signal of its field, for example `editor`. The CSS of the components must give the
 * `textarea` and the coloured text the same font, size, padding and line height (see `debugger.css`).
 */
fun FlowContent.textEditor(components: DebuggerComponents, text: EditorText) {
    val signal = text.field.signal
    div("text-editor") {
        colours(components, text)
        textArea(classes = "text") {
            id = signal
            spellCheck = false
            readonly = text.readOnly
            bind(text.field)
            attributes["data-on:input__debounce.200ms"] = "@post('${Action.text(text.field).path}')"
            // The coloured text scrolls with the text.
            attributes["data-on:scroll"] =
                "document.getElementById('colours-$signal').scrollTop = el.scrollTop; document.getElementById('colours-$signal').scrollLeft = el.scrollLeft"
        }
    }
    errors(components, text)
}

/** The coloured [text], in the element with the id `colours-<signal>` that a change of the text patches. */
internal fun FlowContent.colours(components: DebuggerComponents, text: EditorText) {
    div("colours") {
        id = "colours-${text.field.signal}"
        attributes["aria-hidden"] = "true"
        with(components) { colouredText(text) }
    }
}

/** The errors of the [text], in the element with the id `errors-<signal>` that a change of the text patches. */
internal fun FlowContent.errors(components: DebuggerComponents, text: EditorText) {
    div("text-errors") {
        id = "errors-${text.field.signal}"
        with(components) { textErrors(text) }
    }
}
