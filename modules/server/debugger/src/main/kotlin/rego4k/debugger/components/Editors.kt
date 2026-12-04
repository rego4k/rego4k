package rego4k.debugger.components

import kotlinx.html.FlowContent
import kotlinx.html.div
import kotlinx.html.id
import kotlinx.html.span
import kotlinx.html.spellCheck
import kotlinx.html.textArea
import kotlinx.html.title
import rego4k.debugger.models.Action
import rego4k.debugger.models.EditorText
import rego4k.debugger.models.Span
import rego4k.encodings.JsonWriter
import rego4k.values.Arr
import rego4k.values.Num
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/**
 * The editor of the [text]: the web component `<rego-editor>` (`rego-editor.js`, a Rocket component), with a `textarea`
 * over the coloured text of the [components]. The browser edits the text in the `textarea`, which has transparent text
 * and a visible caret. The coloured text below it shows the same text, with the same font. At each key, the component
 * writes the coloured text again in the browser, from the tokens of the [Language] of the text. It writes the spans of
 * `DefaultComponents.colouredText`, and it scrolls the coloured text with the `textarea`.
 *
 * The server gives the parse errors: 200 ms after the last change, the page posts the text. The response patches only
 * the errors (see [errors]), not the signals, so that it does not change the text while the user writes. The errors
 * element has the marks of the errors, and the component shows them on the text that the server examined.
 *
 * The `textarea` has the id of the signal of its field, for example `editor`. The CSS of the components must give the
 * `textarea` and the coloured text the same font, size, padding and line height (see `sources.css`). A page with an
 * editor loads the scripts `datastar.js` and `rego-editor.js` of the debugger.
 */
fun FlowContent.textEditor(components: DebuggerComponents, text: EditorText) {
    val signal = text.field.signal
    webComponent(REGO_EDITOR, "text-editor") {
        attributes["language"] = text.language.name.lowercase()
        attributes["errors"] = "errors-$signal"
        colours(components, text)
        textArea(classes = "text") {
            id = signal
            spellCheck = false
            readonly = text.readOnly
            bind(text.field)
            attributes["data-on:input__debounce.200ms"] = "@post('${Action.text(text.field).path}')"
        }
    }
    errors(components, text)
}

/** The tag of the web component of [textEditor]. */
const val REGO_EDITOR = "rego-editor"

/** The coloured [text], in the element with the id `colours-<signal>` that a change of the text patches. */
@Rego4kVolatile fun FlowContent.colours(components: DebuggerComponents, text: EditorText) {
    div("colours") {
        id = "colours-${text.field.signal}"
        attributes["aria-hidden"] = "true"
        with(components) { colouredText(text) }
    }
}

/**
 * The errors of the [text], in the element with the id `errors-<signal>` that a change of the text patches. The element
 * has the marks of the errors (`data-marks`, `[[offset, message], ...]`), and the hash of the text that has them
 * (`data-hash`, Java's `String.hashCode`). Thus `<rego-editor>` shows the marks only on that text.
 */
@Rego4kVolatile fun FlowContent.errors(components: DebuggerComponents, text: EditorText) {
    div("text-errors") {
        id = "errors-${text.field.signal}"
        attributes["data-hash"] = text.text.hashCode().toString()
        attributes["data-marks"] = JsonWriter.write(Arr(text.marks.map { (offset, message) -> Arr(Num(offset), Str(message)) }), escapeHtml = false).toString()
        with(components) { textErrors(text) }
    }
}

/**
 * The coloured [spans] of a text, for example in a `pre`. Each span with a token class has its CSS class, for example
 * `tok-keyword` (see `sources.css`). A span with an error has the class `tok-error` and the error as its title.
 */
fun FlowContent.spans(spans: List<Span>) {
    for (span in spans) {
        val classes = listOfNotNull(span.token?.cssClass, "tok-error".takeIf { span.error != null })
        if (classes.isEmpty()) +span.text
        else span(classes.joinToString(" ")) {
            span.error?.let { title = it }
            +span.text
        }
    }
}
