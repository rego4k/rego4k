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
import rego4k.debugger.components.Part
import rego4k.debugger.components.Parts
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
            script(type = "module", src = "colours.js") {}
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
     * The [parts] in the [state], each in its element with its id, for a patch of these elements. The parts that a
     * layout does not place have no element in the page, and the client ignores their patch.
     */
    fun parts(state: PageState, parts: Collection<Part>): String {
        val all = Parts(components, pageModel(state, colours, catalog))
        return parts.joinToString("") { part -> createHTML(prettyPrint = false).div { with(all) { render(part) } }.removePrefix("<div>").removeSuffix("</div>") }
    }

    /** The errors of the editor of the [field] in the [signals]: the element that a change of the text patches (see `textEditor`). */
    fun text(signals: Signals, field: Field): String {
        val text = when (field) {
            Field.QUERY -> colours.query(signals.query, readOnly = !signals.editing)
            Field.EDITOR -> colours.file(SourceFile(signals.fileName, signals.editor))
            Field.INPUT -> colours.json(field, "the input", signals.input, readOnly = false)
            Field.FILE_NAME -> throw IllegalArgumentException("the file name has no colours")
        }
        return createHTML(prettyPrint = false).div { errors(components, text) }.removePrefix("<div>").removeSuffix("</div>")
    }

    companion object {
        /** The id of the element that holds the layout. */
        const val ID = "debugger"
    }
}
