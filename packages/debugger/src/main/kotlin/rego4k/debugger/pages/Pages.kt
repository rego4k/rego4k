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
import rego4k.debugger.components.DebuggerComponents
import rego4k.debugger.components.Parts
import rego4k.debugger.signals.writeSignals

/**
 * The HTML of the page of the debugger, with the [components]. The server makes the frame: the `head` with the Datastar
 * client, the `body` with the signals, and the element with the id [ID] that holds the layout of the components.
 * Each response of an action replaces that element (see [element]).
 */
class Pages(private val components: DebuggerComponents) {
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
        with(components) { layout(Parts(components, pageModel(state))) }
    }

    companion object {
        /** The id of the element that holds the layout. */
        const val ID = "debugger"
    }
}
