package rego4k.site.layouts

import kotlinx.html.BODY
import kotlinx.html.FlowContent
import kotlinx.html.a
import kotlinx.html.article
import kotlinx.html.body
import kotlinx.html.div
import kotlinx.html.footer
import kotlinx.html.h2
import kotlinx.html.head
import kotlinx.html.header
import kotlinx.html.html
import kotlinx.html.li
import kotlinx.html.link
import kotlinx.html.main
import kotlinx.html.meta
import kotlinx.html.nav
import kotlinx.html.p
import kotlinx.html.span
import kotlinx.html.stream.createHTML
import kotlinx.html.title
import kotlinx.html.ul
import kotlinx.html.unsafe
import rego4k.site.pages.Contents
import rego4k.site.pages.Entry
import rego4k.site.pages.Page

/**
 * The frame of each page: the `head` with the fonts, the tokens of the design system and the styles of the site, the
 * navigation, and the footer. The styles are in `site.css`, next to this file.
 */
object Layout {
    const val DEMO = "https://demo.rego4k.dev"
    const val GITHUB = "https://github.com/rego4k/rego4k"

    /**
     * The stylesheet of the fonts from Fontshare: Cabinet Grotesk and Satoshi. The ITF Free Font License forbids their
     * distribution through a public repository, so they load from Fontshare (the owner's decision, 2026-12-03).
     * JetBrains Mono is in `design-system/fonts/`, under the OFL. See `DESIGN.md`.
     */
    const val FONTSHARE = "https://api.fontshare.com/v2/css?f[]=cabinet-grotesk@700,800&f[]=satoshi@400,500,700&display=swap"

    /** The page with the [title] and the [description] in its `head`, and the [content] between the navigation and the footer. */
    fun document(title: String, description: String, content: BODY.() -> Unit): String = "<!doctype html>\n" + createHTML(prettyPrint = false).html {
        attributes["lang"] = "en"
        head {
            meta(charset = "utf-8")
            meta(name = "viewport", content = "width=device-width, initial-scale=1")
            title(title)
            meta(name = "description", content = description)
            link(rel = "icon", href = "/design-system/assets/favicon.svg", type = "image/svg+xml")
            link(rel = "preconnect", href = "https://api.fontshare.com")
            link(rel = "preconnect", href = "https://cdn.fontshare.com") { attributes["crossorigin"] = "" }
            link(rel = "stylesheet", href = FONTSHARE)
            link(rel = "stylesheet", href = "/design-system/fonts/fonts.css")
            link(rel = "stylesheet", href = "/design-system/tokens.css")
            link(rel = "stylesheet", href = "/site.css")
        }
        body {
            header("wrap site-nav") {
                brand()
                nav {
                    attributes["aria-label"] = "Main"
                    ul {
                        li { a("/#start") { +"Get started" } }
                        li { a("/docs/") { +"Docs" } }
                        li { a("/#tour") { +"What it adds" } }
                        li { a("/#proof") { +"Facts" } }
                        li { a(DEMO) { +"Demo" } }
                        li { a(GITHUB) { +"GitHub" } }
                    }
                }
            }
            content()
            siteFooter()
        }
    }

    /**
     * The page of a Markdown [page]: its article, and the list of the pages beside it. A page of the docs has the
     * sidebar of the docs in place of the list.
     */
    fun article(page: Page): String = if (Contents.isDocs(page.path)) docsArticle(page) else document("${page.title} | rego4k", page.description) {
        main("wrap doc") {
            article("prose") { unsafe { +page.html } }
            nav("doc-nav") {
                attributes["aria-label"] = "Pages"
                contents("Get started", Contents.guides, page.path)
                contents("Reference", Contents.reference, page.path)
            }
        }
    }

    /** A page of the docs: the sidebar with the sections of the docs, and the article. */
    private fun docsArticle(page: Page): String = document("${page.title} | rego4k docs", page.description) {
        main("wrap docs") {
            article("prose") { unsafe { +page.html } }
            nav("docs-nav") {
                attributes["aria-label"] = "Docs"
                p("docs-label") { +"Docs" }
                for (section in Contents.docs) contents(section.heading, section.entries, page.path)
            }
        }
    }

    private fun FlowContent.contents(heading: String, entries: List<Entry>, current: String) {
        h2 { +heading }
        ul {
            for (entry in entries) li {
                a(entry.path) {
                    if (entry.path == current) attributes["aria-current"] = "page"
                    +entry.label
                }
            }
        }
    }

    /** The mark and the wordmark, with a link to the home page. The mark is inline, so that it follows the theme. */
    private fun FlowContent.brand() {
        a("/", classes = "brand") {
            attributes["aria-label"] = "rego4k home"
            unsafe { +MARK }
            span("wordmark") { +"rego"; span { +"4k" } }
        }
    }

    private fun BODY.siteFooter() {
        footer("site-footer") {
            div("wrap footer-grid") {
                div {
                    brand()
                    p("muted") { +"An implementation of Rego in Kotlin for JVM applications, under the Apache 2.0 licence." }
                }
                div {
                    h2 { +"Get started" }
                    ul { for (entry in Contents.guides) li { a(entry.path) { +entry.label } } }
                }
                div {
                    h2 { +"Docs" }
                    ul { for (section in Contents.docs) li { a(section.entries.first().path) { +section.heading } } }
                }
                div {
                    h2 { +"Reference" }
                    ul { for (entry in Contents.reference) li { a(entry.path) { +entry.label } } }
                }
                div {
                    h2 { +"Project" }
                    ul {
                        li { a(GITHUB) { +"github.com/rego4k/rego4k" } }
                        li { a(DEMO) { +"demo.rego4k.dev" } }
                    }
                }
            }
        }
    }

    /** The braces mark of `design-system/assets/logo.svg`, with the classes of the design system for its colours. */
    private const val MARK = """<svg class="mark" viewBox="0 0 32 32" aria-hidden="true"><path class="brace" d="M10 4 C6 4 6 6.5 6 10 L6 13 C6 15 4.5 16 3 16 C4.5 16 6 17 6 19 L6 22 C6 25.5 6 28 10 28"/><path class="brace" d="M22 4 C26 4 26 6.5 26 10 L26 13 C26 15 27.5 16 29 16 C27.5 16 26 17 26 19 L26 22 C26 25.5 26 28 22 28"/><path class="check" d="M12.4 16.45 L14.92 18.97 L19.6 13.12"/></svg>"""
}
