package rego4k.demo.pages

import kotlinx.html.FlowContent
import kotlinx.html.HEAD
import kotlinx.html.MAIN
import kotlinx.html.a
import kotlinx.html.body
import kotlinx.html.head
import kotlinx.html.html
import kotlinx.html.id
import kotlinx.html.lang
import kotlinx.html.link
import kotlinx.html.main
import kotlinx.html.meta
import kotlinx.html.nav
import kotlinx.html.script
import kotlinx.html.stream.createHTML
import kotlinx.html.style
import kotlinx.html.title
import kotlinx.html.unsafe
import rego4k.debugger.components.PageFrame
import rego4k.debugger.components.sourceStyles
import rego4k.demo.files.DemoFiles
import rego4k.optins.Rego4kVolatile
import rego4k.server.docs.pages.DocsFrame
import java.util.Base64

// The layout of each page of the demo: the navigation at the top, and the content below it. The debugger has the same
// navigation (see PAGE_FRAME), and so has the page of the OpenAPI descriptions (see DOCS_FRAME).

/**
 * A page of the demo with the [title], the [classes] of its `body` and the [content]. The page has the Datastar client
 * and the colours of the editors of the debugger, and the styles of its sources (`sourceStyles`): the colours, the
 * coloured text, the explorer, the code view, the editors and the IDE layout. A page of text has the class `page`. A
 * page that fills the window, as the debugger, has the class `window` (see `demo.css`).
 */
@OptIn(Rego4kVolatile::class)
internal fun document(title: String, classes: String, content: MAIN.() -> Unit): String = "<!doctype html>\n" + createHTML(prettyPrint = false).html {
    lang = "en"
    head {
        sourceStyles()
        common(title)
        script(type = "module", src = "/debugger/datastar.js") {}
        script(type = "module", src = "/debugger/colours.js") {}
    }
    body(classes = classes) {
        navigation()
        main { content() }
    }
}

/** The frame of the pages of the components, for example the debugger: the navigation of the demo above the page. */
val PAGE_FRAME = PageFrame { page ->
    lang = "en"
    head {
        common(page.title)
        page.head(this)
    }
    body(classes = "window") {
        navigation()
        main { page.content(this) }
    }
}

/** The frame of the page of the OpenAPI descriptions: the navigation of the demo above the descriptions. */
val DOCS_FRAME = DocsFrame { docs ->
    lang = "en"
    head {
        common("OpenAPI")
        docs.head(this)
    }
    body {
        navigation()
        main { docs.content(this) }
    }
}

/** The parts of the `head` of each page: the character set, the [title] and the styles of the demo. */
private fun HEAD.common(title: String) {
    meta(charset = "utf-8")
    meta(name = "viewport", content = "width=device-width, initial-scale=1")
    title("$title - rego4k demo")
    link(rel = "icon", type = "image/svg+xml", href = FAVICON)
    style { unsafe { +STYLESHEET } }
}

/** The navigation at the top of each page: the pages of the demo, then the site and the code of rego4k on the right. */
private fun FlowContent.navigation() {
    nav {
        id = "navigation"
        a("/", classes = "home") {
            unsafe { +MARK }
            +"rego4k demo"
        }
        a("/") { +"Policies" }
        a("/debugger/") { +"Debugger" }
        a("/shaking/") { +"Tree shaking" }
        a("/openapi") { +"OpenAPI" }
        a("https://rego4k.dev", classes = "outside") { +"rego4k.dev" }
        a("https://github.com/rego4k/rego4k") { +"GitHub" }
    }
}

/**
 * The favicon of each page: the braces mark of rego4k, `favicon.svg` next to this file, as a data URL. It switches its
 * colours with the colour scheme of the browser, because a tab can be light or dark.
 */
private val FAVICON = "data:image/svg+xml;base64," +
    Base64.getEncoder().encodeToString(DemoFiles.file("pages/favicon.svg").readBytes())

/** The braces mark in the navigation, `mark-dark.svg` next to this file. The navigation is always dark. */
private val MARK = DemoFiles.file("pages/mark-dark.svg").readText().trim()

/** The styles of the demo: `demo.css`, next to this file. */
private val STYLESHEET = DemoFiles.file("pages/demo.css").readText()
