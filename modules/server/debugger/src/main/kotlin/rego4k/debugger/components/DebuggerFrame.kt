package rego4k.debugger.components

import kotlinx.html.FlowContent
import kotlinx.html.HEAD
import kotlinx.html.HTML
import kotlinx.html.body
import kotlinx.html.head
import kotlinx.html.lang
import kotlinx.html.meta
import kotlinx.html.title

/**
 * The HTML document around the debugger. A host application gives its own frame to put the debugger in its layout:
 * a top navigation, a side navigation, breadcrumbs, its own stylesheets and scripts. The [page] function writes the
 * document. It must call [DebuggerElements.head] in the `head`, and [DebuggerElements.content] one time in the `body`
 * at the place of the debugger.
 *
 * The debugger fills the height of its box, and the page does not scroll, so give the element around the content a
 * height. Each response of an action patches only the elements of the debugger, so the parts of the frame stay. [DEFAULT] is
 * the frame of the debugger when it runs alone. [DebuggerComponents] gives the look of the parts of the debugger.
 *
 * ```
 * val frame = DebuggerFrame { debugger ->
 *     head { title("Policies"); link(rel = "stylesheet", href = "/assets/host.css"); debugger.head(this) }
 *     body { nav { a("/") { +"Home" } }; main { debugger.content(this) } }
 * }
 * ```
 */
class DebuggerFrame(val page: HTML.(debugger: DebuggerElements) -> Unit) {
    companion object {
        /** The frame of the debugger when it runs alone: a page with the title `rego4k debugger` and only the debugger. */
        val DEFAULT = DebuggerFrame { debugger ->
            lang = "en"
            head {
                meta(charset = "utf-8")
                meta(name = "viewport", content = "width=device-width, initial-scale=1")
                title("rego4k debugger")
                debugger.head(this)
            }
            body(classes = "debugger") { debugger.content(this) }
        }
    }
}

/**
 * The elements of the debugger in a [DebuggerFrame]: [head] writes the Datastar client and the styles of the
 * components, and [content] writes the element of the debugger with all the signals of the page.
 */
class DebuggerElements(val head: HEAD.() -> Unit, val content: FlowContent.() -> Unit)
