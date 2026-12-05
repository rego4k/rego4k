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
 * The HTML document around a page that the components make, for example the debugger or the tree shaking page of
 * `rego4k-server-shaking`. A host application gives its own frame to put such a page in its layout: a top navigation, a
 * side navigation, breadcrumbs, its own stylesheets and scripts. The same frame can hold each of these pages. The [page]
 * function writes the document. It must call [PageElements.head] in the `head`, and [PageElements.content] one time in
 * the `body` at the place of the page.
 *
 * In a wide window, the page fills the height of its box, and the document does not scroll, so give the element around
 * the content a height there. In a narrow window, the document scrolls. Each response of an action patches only the
 * elements of the page, so the parts of the frame stay. [DEFAULT] is the frame of a page when it runs alone. [DebuggerComponents] gives the look of the parts of the debugger.
 *
 * ```
 * val frame = PageFrame { page ->
 *     head { title("${page.title} - Admin"); link(rel = "stylesheet", href = "/assets/host.css"); page.head(this) }
 *     body { nav { a("/") { +"Home" } }; main { page.content(this) } }
 * }
 * ```
 */
class PageFrame(val page: HTML.(page: PageElements) -> Unit) {
    companion object {
        /** The frame of a page when it runs alone: the title of the page, for example `Debugger - rego4k`, and only the page. */
        val DEFAULT = PageFrame { page ->
            lang = "en"
            head {
                meta(charset = "utf-8")
                meta(name = "viewport", content = "width=device-width, initial-scale=1")
                title("${page.title} - rego4k")
                page.head(this)
            }
            body(classes = "alone") { page.content(this) }
        }
    }
}

/**
 * The elements of a page in a [PageFrame]: its [title], for example `Debugger`, then [head], which writes the scripts
 * and the styles of the page, and [content], which writes the element of the page with all its signals.
 */
class PageElements(val title: String, val head: HEAD.() -> Unit, val content: FlowContent.() -> Unit)
