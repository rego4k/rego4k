package rego4k.debugger.pages

import kotlinx.html.body
import kotlinx.html.div
import kotlinx.html.head
import kotlinx.html.html
import kotlinx.html.id
import kotlinx.html.lang
import kotlinx.html.meta
import kotlinx.html.script
import kotlinx.html.stream.createHTML
import kotlinx.html.title
import kotlinx.html.unsafe
import rego4k.debugger.catalogs.BundleCatalog
import rego4k.debugger.components.DebuggerComponents
import rego4k.debugger.components.Parts
import rego4k.debugger.components.colours
import rego4k.debugger.components.errors
import rego4k.debugger.colours.Colours
import rego4k.debugger.models.Field
import rego4k.debugger.signals.Signals
import rego4k.debugger.signals.SourceFile
import rego4k.debugger.signals.writeSignals

/**
 * The HTML of the page of the debugger, with the [components] and the bundles of the [catalog], if there is one. The server makes the frame: the `head` with the Datastar
 * client, the `body` with the signals, and the element with the id [ID] that holds the layout of the components.
 * Each response of an action replaces that element (see [element]).
 */
internal class Pages(private val components: DebuggerComponents, private val colours: Colours, private val catalog: BundleCatalog?) {
    /** The whole page in the [state]. */
    fun document(state: PageState): String = "<!doctype html>\n" + createHTML(prettyPrint = false).html {
        lang = "en"
        head {
            meta(charset = "utf-8")
            meta(name = "viewport", content = "width=device-width, initial-scale=1")
            title("rego4k debugger")
            script(type = "module", src = "datastar.js") {}
            with(components) { styles() }
        }
        body {
            attributes["data-signals"] = writeSignals(state.signals)
            unsafe { +element(state) }
        }
    }

    /** The element with the id [ID] in the [state]. */
    fun element(state: PageState): String = createHTML(prettyPrint = false).div {
        id = ID
        with(components) { layout(Parts(components, pageModel(state, colours, catalog))) }
    }

    /**
     * The coloured text and the errors of the editor of the [field] in the [signals]: the two elements that a change of
     * the text patches (see `textEditor`).
     */
    fun text(signals: Signals, field: Field): String {
        val text = when (field) {
            Field.QUERY -> colours.query(signals.query, readOnly = !signals.editing)
            Field.EDITOR -> colours.file(SourceFile(signals.fileName, signals.editor))
            Field.INPUT -> colours.json(field, "the input", signals.input, readOnly = false)
            Field.FILE_NAME -> throw IllegalArgumentException("the file name has no colours")
        }
        // The two elements, without the div that holds them.
        return createHTML(prettyPrint = false).div {
            colours(components, text)
            errors(components, text)
        }.removePrefix("<div>").removeSuffix("</div>")
    }

    companion object {
        /** The id of the element that holds the layout. */
        const val ID = "debugger"
    }
}
