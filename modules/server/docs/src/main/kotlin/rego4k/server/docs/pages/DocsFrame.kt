package rego4k.server.docs.pages

import kotlinx.html.FlowContent
import kotlinx.html.HEAD
import kotlinx.html.HTML
import kotlinx.html.body
import kotlinx.html.head
import kotlinx.html.lang
import kotlinx.html.meta
import kotlinx.html.title

/**
 * The HTML document around the descriptions. A host application gives its own frame to put the page in its layout, for
 * example with its navigation. The [page] function writes the document. It must call [DocsElements.head] in the
 * `head`, and [DocsElements.content] one time in the `body`. [DEFAULT] is a page with only the descriptions.
 *
 * ```
 * val frame = DocsFrame { docs ->
 *     head { title("API"); docs.head(this) }
 *     body { nav { a("/") { +"Home" } }; main { docs.content(this) } }
 * }
 * ```
 */
class DocsFrame(val page: HTML.(docs: DocsElements) -> Unit) {
    companion object {
        /** A page with the title `rego4k API` and only the descriptions. */
        val DEFAULT = DocsFrame { docs ->
            lang = "en"
            head {
                meta(charset = "utf-8")
                meta(name = "viewport", content = "width=device-width, initial-scale=1")
                title("rego4k API")
                docs.head(this)
            }
            body { docs.content(this) }
        }
    }
}

/** The elements of the page in a [DocsFrame]: [head] writes the styles, and [content] writes the descriptions. */
class DocsElements(val head: HEAD.() -> Unit, val content: FlowContent.() -> Unit)
