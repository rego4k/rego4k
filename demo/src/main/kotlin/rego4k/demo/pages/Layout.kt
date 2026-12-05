package rego4k.demo.pages

import kotlinx.html.FlowContent
import kotlinx.html.HEAD
import kotlinx.html.HTML
import kotlinx.html.MAIN
import kotlinx.html.a
import kotlinx.html.footer
import kotlinx.html.li
import kotlinx.html.ul
import kotlinx.html.ButtonType
import kotlinx.html.body
import kotlinx.html.button
import kotlinx.html.div
import kotlinx.html.head
import kotlinx.html.html
import kotlinx.html.id
import kotlinx.html.lang
import kotlinx.html.link
import kotlinx.html.main
import kotlinx.html.meta
import kotlinx.html.nav
import kotlinx.html.script
import kotlinx.html.span
import kotlinx.html.stream.createHTML
import kotlinx.html.style
import kotlinx.html.title
import kotlinx.html.unsafe
import rego4k.debugger.components.PageFrame
import rego4k.debugger.components.sourceStyles
import rego4k.debugger.scripts.Script
import rego4k.demo.files.DemoFiles
import rego4k.demo.pages.decisions.DecisionKind
import rego4k.demo.themes.themeChoice
import rego4k.debugger.scripts.firstPaint
import rego4k.debugger.scripts.requestFailure
import rego4k.optins.Rego4kVolatile
import rego4k.server.styles.Tokens
import rego4k.server.docs.pages.DocsFrame

// The layout of each page of the demo: the navigation at the top, the content below it, and the modules of the demo in
// the footer. The debugger has the same
// navigation (see PAGE_FRAME), and so has the page of the OpenAPI descriptions (see DOCS_FRAME).

/** The path of the design tokens of the server modules in the demo: `tokens.css`, next to this file. */
const val TOKENS_PATH = "/tokens.css"

/**
 * The design tokens of the pages of the server modules in the demo: the default tokens, then `tokens.css`, which gives
 * each token a token of the design system of rego4k.dev (see `Tokens`).
 */
val DEMO_TOKENS = Tokens(listOf(TOKENS_PATH))

/**
 * A page of the demo with the [title], the [classes] of its `body`, the [docs] of the page on rego4k.dev below the
 * navigation, and the [content]. The page has the Datastar client
 * and the colours of the editors of the debugger, and the styles of its sources (`sourceStyles`): the colours, the
 * coloured text, the explorer, the code view, the editors and the IDE layout. A page of text has the class `page`. A
 * page that fills the window, as the debugger, has the class `window` (see `demo.css`). If [indexed] is false, the page
 * asks the search engines not to index it (see `Robots`).
 */
@OptIn(Rego4kVolatile::class)
internal fun document(title: String, classes: String, docs: List<DocsLink>, indexed: Boolean = true, content: MAIN.() -> Unit): String = "<!doctype html>\n" + createHTML(prettyPrint = false).html {
    lang = "en"
    demoHead(title, indexed) {
        sourceStyles(DEMO_TOKENS)
        for (script in Script.entries) script(type = "module", src = "/debugger/${script.fileName}") {}
    }
    body(classes = classes) {
        navigation()
        docsLinks(docs)
        main { content() }
        requestFailure()
        modules()
    }
}

/**
 * The frame of the pages of the components, for example the debugger: the navigation of the demo above the page, and the
 * links to the docs of the page, by its title. The state of these pages is in their URLs and their signals, so the
 * search engines must not index them.
 */
val PAGE_FRAME = PageFrame { page ->
    lang = "en"
    demoHead(page.title, indexed = false) { page.head(this) }
    body(classes = "window") {
        navigation()
        docsLinks(
            when (page.title) {
                "Debugger" -> listOf(DocsLinks.DEBUGGER, DocsLinks.EDITOR)
                "Tree shaking" -> listOf(DocsLinks.SHAKING)
                else -> emptyList()
            },
        )
        main { page.content(this) }
        modules()
    }
}

/** The frame of the page of the OpenAPI descriptions: the navigation of the demo above the descriptions. */
@OptIn(Rego4kVolatile::class)
val DOCS_FRAME = DocsFrame { docs ->
    lang = "en"
    demoHead("OpenAPI", indexed = true) {
        for (script in Script.entries) script(type = "module", src = "/debugger/${script.fileName}") {}
        docs.head(this)
    }
    body {
        navigation()
        docsLinks(listOf(DocsLinks.OPENAPI))
        main { docs.content(this) }
        modules()
    }
}

/**
 * The footer of each page: the modules of rego4k that the demo is built from ([DocsLinks.MODULES]), each as a chip that
 * links to its section of the docs.
 */
private fun FlowContent.modules() {
    footer("modules") {
        id = "modules"
        span { +"This demo is built from these modules:" }
        ul("chips") {
            for (module in DocsLinks.MODULES) li { a(module.href, classes = "chip") { id = module.id; +module.label } }
        }
    }
}

/** The [links] of a page to the docs on rego4k.dev, in a line below the navigation. No links give no line. */
internal fun FlowContent.docsLinks(links: List<DocsLink>) {
    if (links.isEmpty()) return
    div("docs-links") {
        for (link in links) docsLink(link)
    }
}

/** The [link] to a page of the docs, with an arrow before its label. */
internal fun FlowContent.docsLink(link: DocsLink) {
    a(link.href, classes = "docs-link") {
        id = link.id
        +"→ ${link.label}"
    }
}

/**
 * The `head` of each page: the character set, the script that sets the theme before the first paint (`firstPaint`), the [title], the favicon, the fonts and the tokens of the design system
 * of rego4k.dev, then the scripts and the styles of the [page], and last the styles of the demo. Thus a rule of
 * `demo.css` wins over a rule of the page with the same specificity. The demo serves the files of the design system at
 * `/design-system/` (see `DemoFiles`). If the page is not [indexed], it has `<meta name="robots" content="noindex">`.
 */
private fun HTML.demoHead(title: String, indexed: Boolean, page: HEAD.() -> Unit) = head {
    meta(charset = "utf-8")
    meta(name = "viewport", content = "width=device-width, initial-scale=1")
    firstPaint()
    if (!indexed) meta(name = "robots", content = "noindex")
    title("$title - rego4k demo")
    link(rel = "icon", type = "image/svg+xml", href = "/design-system/assets/favicon.svg")
    link(rel = "preconnect", href = "https://api.fontshare.com")
    link(rel = "preconnect", href = "https://cdn.fontshare.com") { attributes["crossorigin"] = "" }
    link(rel = "stylesheet", href = FONTSHARE)
    link(rel = "stylesheet", href = "/design-system/fonts/fonts.css")
    link(rel = "stylesheet", href = "/design-system/tokens.css")
    page()
    style { unsafe { +STYLESHEET } }
}

/**
 * The stylesheet of the fonts from Fontshare: Cabinet Grotesk and Satoshi. Their licence forbids their distribution
 * through a public repository, so they load from Fontshare (see `DESIGN.md` of the design system). The site has the
 * same URL in its `Layout`, because the demo does not depend on the module of the site.
 */
internal const val FONTSHARE = "https://api.fontshare.com/v2/css?f[]=cabinet-grotesk@700,800&f[]=satoshi@400,500,700&display=swap"

/**
 * The navigation at the top of each page, in the look of rego4k.dev: the mark and the wordmark, the pages of the demo,
 * with Decisions on the first bundle and its first example (see [DecisionKind]), then the site and the code of rego4k on the right, and the control of the theme (see `themeChoice`).
 * In a narrow window, they are in a menu that the button **Menu** opens, and Escape closes. The signal `_menu` is true
 * while the menu is open. It is local to the page: Datastar does not send a signal with a `_`.
 */
private fun FlowContent.navigation() {
    nav {
        id = "navigation"
        attributes["data-signals"] = """{"_menu": false}"""
        attributes["data-on:keydown"] = "evt.key === 'Escape' && (\$_menu = false)"
        a("/", classes = "home") {
            unsafe { +MARK }
            span("wordmark") { +"rego"; span { +"4k" } }
            +" "
            span("product") { +"demo" }
        }
        button(type = ButtonType.button, classes = "menu-button") {
            id = "menu-button"
            attributes["aria-controls"] = "menu"
            attributes["aria-expanded"] = "false"
            attributes["data-attr:aria-expanded"] = "String(\$_menu)"
            attributes["data-on:click"] = "\$_menu = !\$_menu"
            +"Menu"
        }
        div("menu") {
            id = "menu"
            attributes["data-class:open"] = "\$_menu"
            a("/") { +"Policies" }
            a(DecisionKind.UNSIGNED.path) { +"Decisions" }
            a(DEBUG) { +"Debugger" }
            a("/shaking/") { +"Tree shaking" }
            a("/openapi") { +"OpenAPI" }
            a("https://rego4k.dev", classes = "outside") { +"rego4k.dev" }
            a("https://github.com/rego4k/rego4k") { +"GitHub" }
            themeChoice()
        }
    }
}

/**
 * The braces mark in the navigation: `assets/favicon.svg` of the design system, inline and without its own styles.
 * Thus the tokens give its colours, also when a page sets the theme with `data-theme` (see `demo.css`).
 */
private val MARK = DemoFiles.file("design-system/assets/favicon.svg").readText().trim()
    .replace(Regex("<style>.*</style>\\s*", RegexOption.DOT_MATCHES_ALL), "")
    .replace("<svg ", """<svg aria-hidden="true" """)

/** The styles of the demo: `demo.css`, next to this file. */
private val STYLESHEET = DemoFiles.file("pages/demo.css").readText()
