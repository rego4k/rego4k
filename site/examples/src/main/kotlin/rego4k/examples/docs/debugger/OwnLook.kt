package rego4k.examples.docs.debugger

import kotlinx.html.FlowContent
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.head
import kotlinx.html.header
import kotlinx.html.id
import kotlinx.html.main
import kotlinx.html.style
import kotlinx.html.title
import rego4k.Rego
import rego4k.debugger.components.DefaultComponents
import rego4k.debugger.components.PageFrame
import rego4k.debugger.components.on
import rego4k.debugger.components.textEditor
import rego4k.debugger.models.Toolbar
import rego4k.debugger.server.Debugger
import rego4k.server.styles.Tokens

// example docs-debugger-components
/**
 * The look of the debugger, with plain buttons in the toolbar.
 * The other parts keep the look of [DefaultComponents].
 */
class PlainButtons : DefaultComponents() {
    override fun FlowContent.toolbar(toolbar: Toolbar) {
        textEditor(this@PlainButtons, toolbar.query)
        for (command in toolbar.buttons) {
            button(classes = "my-button") {
                id = command.id
                disabled = !command.enabled
                on(command.action)
                +command.label
            }
        }
    }
}
// example end

/** The debugger with [PlainButtons], on a page of an application with its own header, colours and fonts. */
fun ownLook(rego: Rego): Debugger {
    // example docs-debugger-frame
    val frame = PageFrame { debugger ->
        head {
            title("Policies - My application")
            debugger.head(this)
        }
        body {
            header { +"My application" }
            main {
                // the colours and the fonts of the debugger
                style = "--accent: #0b7a53; --mono: ui-monospace, monospace"
                debugger.content(this)
            }
        }
    }
    val debugger = Debugger(rego, PlainButtons(), frame = frame)
    // example end
    return debugger
}

/** The debugger with the design tokens of an application: its stylesheet `/brand/tokens.css` after the default tokens. */
fun brandedLook(rego: Rego): Debugger {
    // example docs-debugger-tokens
    // /brand/tokens.css has :root { --accent: #7b1fa2; --radius: 2px; }
    val tokens = Tokens(listOf("/brand/tokens.css"))
    val debugger = Debugger(rego, DefaultComponents(tokens))
    // example end
    return debugger
}
